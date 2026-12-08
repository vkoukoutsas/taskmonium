package com.vkoukoutsas.taskmonium.core.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthConnectSync
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthStore
import com.vkoukoutsas.taskmonium.core.database.SensitiveHealthDatabase
import com.vkoukoutsas.taskmonium.core.database.TaskmoniumDatabase
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncDataSource
import com.vkoukoutsas.taskmonium.core.datastore.UserPreferencesDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthConnectStatus
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthDataSource
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.ZoneId

/** INFRA-08: [DefaultFitnessRepository]'s reads, hide list, connection and status over real Room tables. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class FitnessRoomRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var db: TaskmoniumDatabase
    private lateinit var sensitive: SensitiveHealthDatabase
    private lateinit var permissions: HealthPermissionState
    private var revoked = 0
    private val day = LocalDate.of(2026, 12, 1)
    private val now = 1_000L
    private val time = object : TimeSource {
        override fun nowMillis() = now
        override fun zone(): ZoneId = ZoneId.of("UTC")
    }

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TaskmoniumDatabase::class.java).allowMainThreadQueries().build()
        sensitive = Room.inMemoryDatabaseBuilder(context, SensitiveHealthDatabase::class.java)
            .allowMainThreadQueries().build()
        permissions = HealthPermissionState(steps = true, exercise = true, history = true, background = true)
    }

    @After
    fun close() {
        db.close()
        sensitive.close()
    }

    private fun dataStore(name: String) =
        PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob())) { tmp.newFile(name) }

    private val status = object : HealthConnectStatus {
        override fun availability() = HealthAvailability.AVAILABLE
        override suspend fun permissions() = permissions
        override suspend fun revokeAll() {
            revoked++
            permissions = HealthPermissionState(steps = false, exercise = false, history = false, background = false)
        }
        override fun declaredTypes() = setOf(HealthDataType.STEPS)
        override fun routesDeclared() = true
    }

    private inline fun <reified T : Any> failing(): T = Proxy.newProxyInstance(
        T::class.java.classLoader,
        arrayOf(T::class.java),
    ) { _, method, _ -> error("Unexpected ${T::class.simpleName} call: ${method.name}") } as T

    private fun repository(syncState: HealthSyncDataSource): DefaultFitnessRepository {
        val store = failing<HealthStore>()
        val source = failing<HealthDataSource>()
        return DefaultFitnessRepository(
            dao = db.fitnessDao(),
            records = db.healthRecordDao(),
            sensitive = sensitive.sensitiveRecordDao(),
            sync = HealthConnectSync(source, status, store, syncState, time, emptySet()),
            healthStatus = status,
            syncState = syncState,
            userPreferences = UserPreferencesDataSource(dataStore("u.preferences_pb")),
            scheduler = object : FitnessImportScheduler {
                override fun scheduleImport() {
                    scheduled++
                }
            },
            timeSource = time,
        )
    }

    private var scheduled = 0

    private fun session(id: String, start: Long, activity: String = "walking") = ActivitySessionEntity(
        hcId = id,
        startMs = start,
        endMs = start + 600,
        zoneOffsetSeconds = 0,
        hcType = 79,
        activity = activity,
        title = "t",
        sourcePackage = "pkg",
        recordingMethod = 3,
        activeMs = 500,
        lastModifiedMs = 1,
        syncedAtMs = 1,
    )

    private val range = TimeRange(0, 10_000, day, day)

    @Test
    fun `hours, sessions and the hide list are read from the tables`() = runTest {
        val repository = repository(HealthSyncDataSource(dataStore("s.preferences_pb")))
        assertThat(repository.observeFirstDataMillis().first()).isNull()

        db.fitnessDao().upsertHours(listOf(FitnessHourEntity("steps", 3_600, 120.0, 1)))
        db.fitnessDao().upsertSessions(
            listOf(session("a", 2_000), session("b", 3_000), session("c", 4_000, activity = "from_the_future")),
        )

        assertThat(repository.observeHours(FitnessMetric.STEPS, range).first().map { it.value }).containsExactly(120.0)
        // A session type this version doesn't know is skipped.
        assertThat(repository.observeSessions(range).first().map { it.id }).containsExactly("a", "b")
        val shown = repository.observeSession("a").first()!!
        assertThat(shown.isManual).isTrue()
        assertThat(shown.activeMillis).isEqualTo(500)
        assertThat(repository.observeSession("none").first()).isNull()
        assertThat(repository.observeFirstDataMillis().first()).isEqualTo(2_000)

        repository.setHidden("a", true)
        assertThat(repository.observeIsHidden("a").first()).isTrue()
        assertThat(repository.observeHiddenSessions().first().map { it.id }).containsExactly("a")
        assertThat(repository.observeSessions(range).first().map { it.id }).containsExactly("b")
        repository.setHidden("a", false)
        assertThat(repository.observeIsHidden("a").first()).isFalse()

        val counts = repository.observeStoredCounts().first()
        assertThat(counts[HealthDataType.STEPS]).isEqualTo(1)
    }

    @Test
    fun `connection, status, disconnect and the sync result`() = runTest {
        val syncState = HealthSyncDataSource(dataStore("s.preferences_pb"))
        val repository = repository(syncState)

        repository.refreshConnection()
        val connected = repository.status.first()
        assertThat(connected.availability).isEqualTo(HealthAvailability.AVAILABLE)
        assertThat(connected.permissions.steps).isTrue()
        assertThat(connected.disconnectedAt).isNull()
        assertThat(repository.declaredTypes()).containsExactly(HealthDataType.STEPS)
        assertThat(repository.routesDeclared()).isTrue()
        assertThat(repository.permissionsToRequest()).isNotNull()

        // No importer can read anything here, so the catch-up reports that nothing is connected.
        assertThat(repository.sync()).isEqualTo(FitnessSyncResult.NotConnected)

        repository.disconnect()
        assertThat(revoked).isEqualTo(1)
        assertThat(repository.status.first().disconnectedAt).isEqualTo(syncState.current().disconnectedAt)
        assertThat(syncState.current().disconnectedAt).isNotNull()

        // Granting access again after Disconnect reconnects.
        permissions = HealthPermissionState(steps = true, exercise = false, history = false, background = false)
        repository.refreshConnection()
        assertThat(syncState.current().disconnectedAt).isNull()
    }
}
