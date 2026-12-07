package com.vkoukoutsas.taskmonium.core.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.fitness.CatalogImporter
import com.vkoukoutsas.taskmonium.core.data.fitness.ExerciseRows
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthConnectSync
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthStore
import com.vkoukoutsas.taskmonium.core.database.dao.FitnessDao
import com.vkoukoutsas.taskmonium.core.database.dao.HealthRecordDao
import com.vkoukoutsas.taskmonium.core.database.dao.SensitiveRecordDao
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepSessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepStageEntity
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncDataSource
import com.vkoukoutsas.taskmonium.core.datastore.UserPreferencesDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthChanges
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthConnectStatus
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRead
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRecordData
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthSession
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthSleep
import com.vkoukoutsas.taskmonium.core.healthconnect.HourValue
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.ZoneId

/** REV-06: [DefaultFitnessRepository.reimportHistory] serializes with [HealthConnectSync] under its mutex. */
class DefaultFitnessRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `reimportHistory waits for an in-flight import before resetting state`() = runTest {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 7)
        val now = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val time = object : TimeSource {
            override fun nowMillis() = now
            override fun zone(): ZoneId = zone
        }
        val importStarted = CompletableDeferred<Unit>()
        val allowImportFinish = CompletableDeferred<Unit>()
        val source = object : HealthDataSource {
            override suspend fun hourly(
                type: HealthDataType,
                fromMillis: Long,
                toMillis: Long,
            ): HealthRead<List<HourValue>> {
                importStarted.complete(Unit)
                allowImportFinish.await()
                return HealthRead.Ok(emptyList())
            }

            override suspend fun sessions(fromMillis: Long, toMillis: Long) = HealthRead.Ok(emptyList<HealthSession>())

            override suspend fun sessionValues(session: HealthSession, readable: Set<HealthDataType>) =
                HealthRead.Ok(emptyMap<String, Double>())

            override suspend fun records(type: HealthDataType, fromMillis: Long, toMillis: Long) =
                HealthRead.Ok(emptyList<HealthRecordData>())

            override suspend fun sleep(fromMillis: Long, toMillis: Long) = HealthRead.Ok(emptyList<HealthSleep>())

            override suspend fun oldestRecordMillis(type: HealthDataType) =
                HealthRead.Ok(if (type == HealthDataType.STEPS) now else null)

            override suspend fun changesToken(types: Set<HealthDataType>) = HealthRead.Ok("token-1")

            override suspend fun changes(token: String) =
                HealthRead.Ok(HealthChanges(emptyMap(), emptySet(), token, tokenExpired = false))
        }
        val status = object : HealthConnectStatus {
            override fun availability() = HealthAvailability.AVAILABLE
            override suspend fun permissions() =
                HealthPermissionState(steps = true, exercise = false, history = true, background = true)
            override suspend fun revokeAll() = Unit
            override fun declaredTypes() = setOf(HealthDataType.STEPS)
            override fun routesDeclared() = false
        }
        val syncState = HealthSyncDataSource(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob())) {
                tmp.newFile("health_sync.preferences_pb")
            },
        )
        val userPrefs = UserPreferencesDataSource(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob())) {
                tmp.newFile("user_prefs.preferences_pb")
            },
        )
        val store = NoopHealthStore()
        val sync = HealthConnectSync(source, status, store, syncState, time, CatalogImporter.all(source, store, time))
        var scheduled = 0
        val repository = DefaultFitnessRepository(
            dao = proxy(),
            records = proxy(),
            sensitive = proxy(),
            sync = sync,
            healthStatus = status,
            syncState = syncState,
            userPreferences = userPrefs,
            scheduler = object : FitnessImportScheduler {
                override fun scheduleImport() {
                    scheduled++
                }
            },
            timeSource = time,
        )

        val importJob = launch { sync.importHistory() }
        importStarted.await()

        val reimportJob = launch { repository.reimportHistory() }
        yield()
        assertThat(reimportJob.isCompleted).isFalse()
        assertThat(scheduled).isEqualTo(0)

        allowImportFinish.complete(Unit)
        importJob.join()
        reimportJob.join()

        val current = syncState.current()
        assertThat(current.importDone).isFalse()
        assertThat(current.importedItems).isEmpty()
        assertThat(scheduled).isEqualTo(1)
    }

    private inline fun <reified T : Any> proxy(): T = Proxy.newProxyInstance(
        T::class.java.classLoader,
        arrayOf(T::class.java),
    ) { _, method, _ -> error("Unexpected ${T::class.simpleName} call: ${method.name}") } as T

    @Suppress("TooManyFunctions")
    private class NoopHealthStore : HealthStore {
        override suspend fun latestHourStart(metric: String): Long? = null
        override suspend fun upsertHours(hours: List<FitnessHourEntity>) = Unit
        override suspend fun latestSessionEnd(): Long? = null
        override suspend fun upsertExercise(rows: List<ExerciseRows>) = Unit
        override suspend fun latestSleepEnd(): Long? = null
        override suspend fun upsertSleep(sessions: List<SleepSessionEntity>, stages: List<SleepStageEntity>) = Unit
        override suspend fun latestRecordStart(recordType: String): Long? = null
        override suspend fun upsertRecords(records: List<HealthRecordEntity>, values: List<HealthRecordValueEntity>) =
            Unit
        override suspend fun latestSensitiveStart(recordType: String): Long? = null
        override suspend fun upsertSensitive(
            records: List<SensitiveRecordEntity>,
            values: List<SensitiveRecordValueEntity>,
        ) = Unit
        override suspend fun markDeleted(ids: Set<String>, atMs: Long) = 0
        override suspend fun deleteAll() = Unit
    }
}
