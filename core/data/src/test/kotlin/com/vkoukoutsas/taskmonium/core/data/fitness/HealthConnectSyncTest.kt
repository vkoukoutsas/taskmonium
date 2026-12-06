package com.vkoukoutsas.taskmonium.core.data.fitness

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.database.dao.ActivitySessionRow
import com.vkoukoutsas.taskmonium.core.database.dao.FitnessDao
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthConnectStatus
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRead
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRecordKind
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthSession
import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** FIT-04..07 without Android: history import (resumable, newest first) and the catch-up window. */
class HealthConnectSyncTest {
    @get:Rule val tmp = TemporaryFolder()

    private val zone: ZoneId = ZoneId.of("Europe/Berlin")
    private val today: LocalDate = LocalDate.of(2026, 12, 2)
    private val time = object : TimeSource {
        var now = at(today, LocalTime.of(15, 0))
        override fun nowMillis() = now
        override fun zone(): ZoneId = this@HealthConnectSyncTest.zone
    }
    private val source = FakeHealthData()
    private val status = FakeStatus()
    private val dao = FakeFitnessDao()
    private val state by lazy {
        HealthSyncDataSource(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob())) {
                tmp.newFile("health_sync.preferences_pb")
            },
        )
    }
    private val sync by lazy { HealthConnectSync(source, status, dao, state, time) }

    private fun at(day: LocalDate, t: LocalTime) = day.atTime(t).atZone(zone).toInstant().toEpochMilli()

    // ---- Catch-up (FIT-07) ----

    @Test
    fun `catch-up starts at yesterday when the newest data is from today`() = runTest {
        dao.hours["steps" to at(today, LocalTime.of(9, 0))] = hourEntity(at(today, LocalTime.of(9, 0)), 500.0)
        assertThat(sync.catchUpStart(time.now, zone)).isEqualTo(at(today.minusDays(1), LocalTime.MIDNIGHT))
    }

    @Test
    fun `catch-up starts at the start of the newest data's day after a gap`() = runTest {
        val fiveDaysAgo = today.minusDays(5)
        dao.sessions["old"] =
            sessionEntity("old", at(fiveDaysAgo, LocalTime.of(18, 0)), at(fiveDaysAgo, LocalTime.of(19, 0)))
        assertThat(sync.catchUpStart(time.now, zone)).isEqualTo(at(fiveDaysAgo, LocalTime.MIDNIGHT))
        // Nothing stored at all: yesterday (the history import covers older data).
        dao.sessions.clear()
        assertThat(sync.catchUpStart(time.now, zone)).isEqualTo(at(today.minusDays(1), LocalTime.MIDNIGHT))
    }

    @Test
    fun `catch-up rereads the last day, picks up late uploads and deletes nothing`() = runTest {
        val morning = at(today, LocalTime.of(8, 0))
        dao.hours["steps" to morning] = hourEntity(morning, 1200.0)
        val kept = at(today.minusDays(1), LocalTime.of(7, 0))
        dao.hours["steps" to kept] = hourEntity(kept, 300.0) // no longer in Health Connect: kept anyway
        // The watch uploaded a later walk of this morning, and last evening's hike after midnight.
        source.steps[morning] = 1500.0
        source.steps[at(today, LocalTime.of(11, 0))] = 2400.0
        val hike =
            health(
                "hike",
                at(today.minusDays(1), LocalTime.of(20, 0)),
                at(today.minusDays(1), LocalTime.of(21, 30)),
                ActivityType.HIKING,
            )
        source.sessions += hike
        source.sessionSteps["hike"] = 6100

        val result = sync.catchUp()

        assertThat(result).isEqualTo(FitnessSyncResult.Success(hoursWritten = 2, sessionsWritten = 1))
        assertThat(dao.hours.getValue("steps" to morning).value).isEqualTo(1500.0)
        assertThat(dao.hours.getValue("steps" to kept).value).isEqualTo(300.0)
        assertThat(dao.sessions.getValue("hike").activity).isEqualTo("hiking")
        assertThat(dao.values.single()).isEqualTo(ActivitySessionValueEntity("hike", "steps", 6100.0))
        assertThat(source.stepRequests.first().first).isEqualTo(at(today.minusDays(1), LocalTime.MIDNIGHT))
        assertThat(state.current().lastSyncAt).isEqualTo(time.now)
    }

    @Test
    fun `other exercise types are never stored`() = runTest {
        source.sessions +=
            health("run", at(today, LocalTime.of(7, 0)), at(today, LocalTime.of(7, 40)), ActivityType.WALKING)
                .copy(hcType = 56) // the fake drops types outside the requested set, like the adapter
        source.dropType = ActivityType.WALKING
        sync.catchUp()
        assertThat(dao.sessions).isEmpty()
    }

    @Test
    fun `without permission or after disconnect nothing is read`() = runTest {
        status.permissions = HealthPermissionState.NONE
        assertThat(sync.catchUp()).isEqualTo(FitnessSyncResult.NotConnected)
        status.permissions = ALL
        state.setDisconnected(1L)
        assertThat(sync.catchUp()).isEqualTo(FitnessSyncResult.NotConnected)
        status.availability = HealthAvailability.UPDATE_REQUIRED
        state.setDisconnected(null)
        assertThat(sync.catchUp()).isEqualTo(FitnessSyncResult.Unavailable)
        assertThat(source.stepRequests).isEmpty()
    }

    @Test
    fun `a failed read writes nothing and is recorded`() = runTest {
        source.failSteps = true
        assertThat(sync.catchUp()).isInstanceOf(FitnessSyncResult.Failed::class.java)
        assertThat(dao.hours).isEmpty()
        assertThat(state.current().lastSyncFailed).isTrue()
    }

    // ---- History import (FIT-06) ----

    @Test
    fun `import goes newest first back to the oldest record and marks every item imported`() = runTest {
        val oldest = today.minusDays(20)
        source.steps[at(oldest, LocalTime.of(10, 0))] = 800.0
        source.steps[at(today.minusDays(10), LocalTime.of(10, 0))] = 900.0
        source.steps[at(today, LocalTime.of(10, 0))] = 100.0
        source.oldest[HealthRecordKind.STEPS] = at(oldest, LocalTime.of(10, 0))

        assertThat(sync.itemsToImport()).hasSize(5) // steps + 4 activity types
        val result = sync.importHistory()

        assertThat(result).isEqualTo(FitnessSyncResult.Success(hoursWritten = 3, sessionsWritten = 0))
        assertThat(dao.hours).hasSize(3)
        val starts = source.stepRequests.map { it.first }
        assertThat(starts).isInOrder(Comparator.reverseOrder<Long>()) // newest chunk first
        assertThat(starts.last()).isEqualTo(at(oldest, LocalTime.MIDNIGHT)) // stops at the oldest day
        assertThat(state.current().importDone).isTrue()
        assertThat(sync.itemsToImport()).isEmpty()
    }

    /** PROD-12 B: everything imported goes, and the next import reads the whole history again. */
    @Test
    fun `delete all removes imported data and lets the history be imported again`() = runTest {
        val oldest = today.minusDays(9)
        source.steps[at(oldest, LocalTime.of(10, 0))] = 800.0
        source.oldest[HealthRecordKind.STEPS] = at(oldest, LocalTime.of(10, 0))
        source.sessions +=
            health("walk", at(today, LocalTime.of(8, 0)), at(today, LocalTime.of(9, 0)), ActivityType.WALKING)
        source.sessionSteps["walk"] = 4000
        sync.importHistory()
        assertThat(dao.hours).isNotEmpty()
        assertThat(dao.sessions).isNotEmpty()
        assertThat(sync.itemsToImport()).isEmpty()

        sync.deleteAll()

        assertThat(dao.hours).isEmpty()
        assertThat(dao.sessions).isEmpty()
        assertThat(dao.values).isEmpty()
        assertThat(state.current().importDone).isFalse()
        assertThat(state.current().importCursorDay).isNull()
        assertThat(sync.itemsToImport()).hasSize(5)
        sync.importHistory()
        assertThat(dao.hours).hasSize(1)
        assertThat(dao.sessions.keys).containsExactly("walk")
    }

    @Test
    fun `an interrupted import resumes at its cursor without rereading`() = runTest {
        val oldest = today.minusDays(30)
        source.oldest[HealthRecordKind.STEPS] = at(oldest, LocalTime.NOON)
        source.rateLimitOnStepCall = 3 // the third chunk hits the limit

        assertThat(sync.importHistory()).isEqualTo(FitnessSyncResult.RateLimited)
        val afterFirst = state.current()
        assertThat(afterFirst.importRateLimited).isTrue()
        assertThat(afterFirst.importDone).isFalse()
        assertThat(afterFirst.importCursorDay).isEqualTo(today.plusDays(1).minusDays(14).toEpochDay())
        val readBefore = source.stepRequests.size

        source.rateLimitOnStepCall = null
        assertThat(sync.importHistory()).isInstanceOf(FitnessSyncResult.Success::class.java)
        val resumedStarts = source.stepRequests.drop(readBefore).map { it.second }
        assertThat(resumedStarts.first()).isEqualTo(at(today.plusDays(1).minusDays(14), LocalTime.MIDNIGHT))
        assertThat(state.current().importDone).isTrue()
        assertThat(state.current().importRateLimited).isFalse()
    }

    @Test
    fun `nothing in Health Connect finishes the import at once`() = runTest {
        assertThat(sync.importHistory()).isEqualTo(FitnessSyncResult.Success(0, 0))
        assertThat(source.stepRequests).isEmpty()
        assertThat(state.current().importDone).isTrue()
    }

    @Test
    fun `an unknown oldest record stops after a run of empty chunks`() = runTest {
        source.failOldest = true
        source.steps[at(today.minusDays(3), LocalTime.NOON)] = 400.0
        sync.importHistory()
        // 1 chunk with data, then MAX_EMPTY_CHUNKS empty ones.
        assertThat(source.stepRequests).hasSize(1 + HealthConnectSync.MAX_EMPTY_CHUNKS.toInt())
        assertThat(state.current().importDone).isTrue()
    }

    @Test
    fun `granting exercise later imports only the activities`() = runTest {
        status.permissions = ALL.copy(exercise = false)
        source.oldest[HealthRecordKind.STEPS] = at(today.minusDays(2), LocalTime.NOON)
        sync.importHistory()
        assertThat(state.current().importedItems).containsExactly("metric:steps")

        status.permissions = ALL
        source.oldest[HealthRecordKind.EXERCISE] = at(today.minusDays(9), LocalTime.NOON)
        source.sessions +=
            health(
                "ride",
                at(today.minusDays(9), LocalTime.NOON),
                at(today.minusDays(9), LocalTime.of(13, 0)),
                ActivityType.BIKING,
            )
        val stepCalls = source.stepRequests.size
        assertThat(sync.itemsToImport()).doesNotContain("metric:steps")
        sync.importHistory()
        assertThat(source.stepRequests).hasSize(stepCalls) // steps not read again
        assertThat(dao.sessions.keys).containsExactly("ride")
        assertThat(sync.itemsToImport()).isEmpty()
    }

    // ---- Fakes ----

    private fun hourEntity(start: Long, steps: Double) = FitnessHourEntity("steps", start, steps, 0)

    private fun sessionEntity(id: String, start: Long, end: Long) = ActivitySessionEntity(
        id, start, end, 3600, 79, "walking", null, "app", null, end - start, 0, 0,
    )

    private fun health(id: String, start: Long, end: Long, type: ActivityType) = HealthSession(
        id = id,
        startMillis = start,
        endMillis = end,
        zoneOffsetSeconds = 3600,
        hcType = 0,
        type = type,
        title = null,
        sourcePackage = "com.watch",
        recordingMethod = null,
        activeMillis = end - start,
        lastModifiedMillis = 0,
    )

    private class FakeStatus : HealthConnectStatus {
        var availability = HealthAvailability.AVAILABLE
        var permissions = ALL
        override fun availability() = availability
        override suspend fun permissions() = permissions
        override suspend fun revokeAll() {
            permissions = HealthPermissionState.NONE
        }
    }

    private class FakeHealthData : HealthDataSource {
        val steps = sortedMapOf<Long, Double>()
        val sessions = mutableListOf<HealthSession>()
        val sessionSteps = mutableMapOf<String, Long>()
        val oldest = mutableMapOf<HealthRecordKind, Long>()
        val stepRequests = mutableListOf<Pair<Long, Long>>()
        var rateLimitOnStepCall: Int? = null
        var failSteps = false
        var failOldest = false
        var dropType: ActivityType? = null

        @Suppress("ReturnCount")
        override suspend fun hourlySteps(fromMillis: Long, toMillis: Long): HealthRead<List<FitnessHour>> {
            stepRequests += fromMillis to toMillis
            if (failSteps) return HealthRead.Failed(IllegalStateException("boom"))
            if (rateLimitOnStepCall == stepRequests.size) return HealthRead.RateLimited
            return HealthRead.Ok(
                steps.filterKeys { it in fromMillis until toMillis }.map { (start, value) ->
                    FitnessHour(FitnessMetric.STEPS, start, value)
                },
            )
        }

        override suspend fun sessions(fromMillis: Long, toMillis: Long, types: Set<ActivityType>) = HealthRead.Ok(
            sessions.filter {
                it.endMillis > fromMillis && it.startMillis < toMillis && it.type in types &&
                    it.type != dropType
            },
        )

        override suspend fun stepsDuring(session: HealthSession): HealthRead<Long?> =
            HealthRead.Ok(sessionSteps[session.id])

        override suspend fun oldestRecordMillis(kind: HealthRecordKind): HealthRead<Long?> =
            if (failOldest) HealthRead.Failed(IllegalStateException("probe")) else HealthRead.Ok(oldest[kind])
    }

    private class FakeFitnessDao : FitnessDao {
        val hours = linkedMapOf<Pair<String, Long>, FitnessHourEntity>()
        val sessions = linkedMapOf<String, ActivitySessionEntity>()
        val values = mutableListOf<ActivitySessionValueEntity>()
        private val changes = MutableStateFlow(0)

        override suspend fun upsertHours(hours: List<FitnessHourEntity>) {
            hours.forEach { this.hours[it.metric to it.startMs] = it }
            changes.value++
        }

        override fun observeHours(metric: String, fromMs: Long, toMs: Long): Flow<List<FitnessHourEntity>> =
            changes.map { hours.values.filter { it.metric == metric && it.startMs in fromMs until toMs } }

        override suspend fun latestHourStart(): Long? = hours.values.maxOfOrNull { it.startMs }
        override fun observeEarliestHourStart(): Flow<Long?> = changes.map { hours.values.minOfOrNull { it.startMs } }
        override suspend fun upsertSessions(sessions: List<ActivitySessionEntity>) {
            sessions.forEach { this.sessions[it.hcId] = it }
        }

        override suspend fun upsertSessionValues(values: List<ActivitySessionValueEntity>) {
            this.values.removeAll { old -> values.any { it.sessionId == old.sessionId && it.metric == old.metric } }
            this.values += values
        }

        override fun observeSessionsInRange(fromMs: Long, toMs: Long): Flow<List<ActivitySessionRow>> =
            changes.map { emptyList() }

        override fun observeSession(hcId: String): Flow<ActivitySessionRow?> = changes.map { null }
        override suspend fun latestSessionEnd(): Long? = sessions.values.maxOfOrNull { it.endMs }
        override fun observeEarliestSessionStart(): Flow<Long?> = changes.map { null }
        override suspend fun hourCount() = hours.size
        override suspend fun sessionCount() = sessions.size
        override suspend fun deleteSessionValues() = values.clear()
        override suspend fun deleteSessions() = sessions.clear()
        override suspend fun deleteHours() {
            hours.clear()
            changes.value++
        }
    }

    private companion object {
        val ALL = HealthPermissionState(steps = true, exercise = true, history = true, background = true)
    }
}
