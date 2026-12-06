package com.vkoukoutsas.taskmonium.core.data.fitness

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.database.dao.ActivitySessionRow
import com.vkoukoutsas.taskmonium.core.database.dao.FitnessDao
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthChanges
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthConnectStatus
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRead
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthSession
import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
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

/** FIT-04..07 and HCD-03 without Android: per-type history import (resumable, newest first) and the catch-up. */
@Suppress("LargeClass") // one scenario per test, sharing the fakes below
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
    private val store: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob())) {
            tmp.newFile("health_sync.preferences_pb")
        }
    }
    private val state by lazy { HealthSyncDataSource(store) }
    private val sync by lazy {
        HealthConnectSync(
            source,
            status,
            dao,
            state,
            time,
            setOf(ExerciseImporter(source, dao, time), StepsImporter(source, dao, time)),
        )
    }

    private fun at(day: LocalDate, t: LocalTime) = day.atTime(t).atZone(zone).toInstant().toEpochMilli()

    private fun midnight(day: LocalDate) = at(day, LocalTime.MIDNIGHT)

    // ---- Catch-up (FIT-07, HCD-03) ----

    @Test
    fun `catch-up starts at the newest day, at the latest yesterday, moved back by changes within a month`() {
        val now = time.now
        val start = { latest: Long?, changed: Long? -> HealthConnectSync.catchUpStart(latest, now, zone, changed) }
        assertThat(start(at(today, LocalTime.of(9, 0)), null)).isEqualTo(midnight(today.minusDays(1)))
        assertThat(start(at(today.minusDays(5), LocalTime.of(19, 0)), null)).isEqualTo(midnight(today.minusDays(5)))
        assertThat(start(null, null)).isEqualTo(midnight(today.minusDays(1)))
        assertThat(start(null, at(today.minusDays(10), LocalTime.NOON))).isEqualTo(midnight(today.minusDays(10)))
        val bounded = midnight(today.minusDays(HealthConnectSync.MAX_CHANGE_LOOKBACK_DAYS))
        assertThat(start(null, at(today.minusDays(400), LocalTime.NOON))).isEqualTo(bounded)
    }

    @Test
    fun `each type catches up from its own newest data`() = runTest {
        dao.hours["steps" to at(today, LocalTime.of(9, 0))] = hourEntity(at(today, LocalTime.of(9, 0)), 500.0)
        val fiveDaysAgo = today.minusDays(5)
        dao.sessions["old"] =
            sessionEntity("old", at(fiveDaysAgo, LocalTime.of(18, 0)), at(fiveDaysAgo, LocalTime.of(19, 0)))

        sync.catchUp()

        assertThat(source.stepRequests.first().first).isEqualTo(midnight(today.minusDays(1)))
        assertThat(source.sessionRequests.single().first).isEqualTo(midnight(fiveDaysAgo))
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
            ).copy(notes = "ridge", deviceType = 1, hasRoute = true, plannedSessionId = "plan")
        source.sessions += hike
        source.sessionSteps["hike"] = 6100

        val result = sync.catchUp()

        assertThat(result).isEqualTo(FitnessSyncResult.Success(hoursWritten = 2, sessionsWritten = 1))
        assertThat(dao.hours.getValue("steps" to morning).value).isEqualTo(1500.0)
        assertThat(dao.hours.getValue("steps" to kept).value).isEqualTo(300.0)
        val stored = dao.sessions.getValue("hike")
        assertThat(stored.activity).isEqualTo("hiking")
        assertThat(stored.notes).isEqualTo("ridge")
        assertThat(stored.hasRoute).isTrue()
        assertThat(stored.plannedSessionId).isEqualTo("plan")
        assertThat(dao.values.single()).isEqualTo(ActivitySessionValueEntity("hike", "steps", 6100.0))
        assertThat(source.stepRequests.first().first).isEqualTo(midnight(today.minusDays(1)))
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
    fun `a failed read writes nothing, is recorded and keeps the changes token`() = runTest {
        source.failSteps = true
        assertThat(sync.catchUp()).isInstanceOf(FitnessSyncResult.Failed::class.java)
        assertThat(dao.hours).isEmpty()
        assertThat(state.current().lastSyncFailed).isTrue()
        assertThat(state.current().changesToken).isNull()
    }

    @Test
    fun `a change to an older record moves that type's catch-up back`() = runTest {
        sync.catchUp() // takes the first token
        assertThat(state.current().changesToken).isEqualTo("token-1")
        assertThat(state.current().changesTypes).containsExactly("steps", "exercise")

        val edited = at(today.minusDays(10), LocalTime.of(9, 0))
        source.changes = HealthChanges(mapOf(HealthDataType.STEPS to edited), emptySet(), "token-next", false)
        source.stepRequests.clear()
        source.sessionRequests.clear()
        sync.catchUp()

        assertThat(source.changesRead).containsExactly("token-1")
        assertThat(source.stepRequests.first().first).isEqualTo(midnight(today.minusDays(10)))
        assertThat(source.sessionRequests.single().first).isEqualTo(midnight(today.minusDays(1)))
        assertThat(state.current().changesToken).isEqualTo("token-next")
    }

    @Test
    fun `an expired token falls back to the normal window and takes a new one`() = runTest {
        sync.catchUp()
        source.changes = HealthChanges(emptyMap(), emptySet(), nextToken = null, tokenExpired = true)
        source.stepRequests.clear()
        sync.catchUp()
        assertThat(source.stepRequests.first().first).isEqualTo(midnight(today.minusDays(1)))
        assertThat(source.tokensIssued).isEqualTo(2)
        assertThat(state.current().changesToken).isEqualTo("token-2")
    }

    @Test
    fun `a token for other types is not used`() = runTest {
        state.setChangesToken("old", setOf("steps"))
        sync.catchUp()
        assertThat(source.changesRead).isEmpty()
        assertThat(state.current().changesToken).isEqualTo("token-1")
    }

    // ---- History import (FIT-06, HCD-03) ----

    @Test
    fun `import goes newest first back to the oldest record and marks every item imported`() = runTest {
        val oldest = today.minusDays(20)
        source.steps[at(oldest, LocalTime.of(10, 0))] = 800.0
        source.steps[at(today.minusDays(10), LocalTime.of(10, 0))] = 900.0
        source.steps[at(today, LocalTime.of(10, 0))] = 100.0
        source.oldest[HealthDataType.STEPS] = at(oldest, LocalTime.of(10, 0))

        assertThat(sync.itemsToImport()).hasSize(5) // steps + 4 activity types
        val result = sync.importHistory()

        assertThat(result).isEqualTo(FitnessSyncResult.Success(hoursWritten = 3, sessionsWritten = 0))
        assertThat(dao.hours).hasSize(3)
        val starts = source.stepRequests.map { it.first }
        assertThat(starts).isInOrder(Comparator.reverseOrder<Long>()) // newest chunk first
        assertThat(starts.last()).isEqualTo(midnight(oldest)) // stops at the oldest day
        assertThat(state.current().importDone).isTrue()
        assertThat(sync.itemsToImport()).isEmpty()
    }

    @Test
    fun `types are imported one after another, each to its own oldest record`() = runTest {
        source.oldest[HealthDataType.STEPS] = at(today.minusDays(3), LocalTime.NOON)
        source.oldest[HealthDataType.EXERCISE] = at(today.minusDays(20), LocalTime.NOON)
        sync.importHistory()
        // Steps (priority 0) first, then exercise.
        assertThat(source.calls.first()).isEqualTo("steps")
        assertThat(source.calls.last()).isEqualTo("sessions")
        val lastSteps = source.calls.indexOfLast { it == "steps" }
        assertThat(lastSteps).isLessThan(source.calls.indexOfFirst { it == "sessions" })
        assertThat(source.stepRequests.last().first).isEqualTo(midnight(today.minusDays(3)))
        assertThat(source.sessionRequests.last().first).isEqualTo(midnight(today.minusDays(20)))
    }

    /** PROD-12 B: everything imported goes, and the next import reads the whole history again. */
    @Test
    fun `delete all removes imported data and lets the history be imported again`() = runTest {
        val oldest = today.minusDays(9)
        source.steps[at(oldest, LocalTime.of(10, 0))] = 800.0
        source.oldest[HealthDataType.STEPS] = at(oldest, LocalTime.of(10, 0))
        source.oldest[HealthDataType.EXERCISE] = at(today, LocalTime.of(8, 0))
        source.sessions +=
            health("walk", at(today, LocalTime.of(8, 0)), at(today, LocalTime.of(9, 0)), ActivityType.WALKING)
        source.sessionSteps["walk"] = 4000
        sync.importHistory()
        sync.catchUp()
        assertThat(dao.hours).isNotEmpty()
        assertThat(dao.sessions).isNotEmpty()
        assertThat(sync.itemsToImport()).isEmpty()
        assertThat(state.current().changesToken).isNotNull()

        sync.deleteAll()

        assertThat(dao.hours).isEmpty()
        assertThat(dao.sessions).isEmpty()
        assertThat(dao.values).isEmpty()
        assertThat(dao.otherTablesCleared).isTrue()
        assertThat(state.current().importDone).isFalse()
        assertThat(state.current().importCursorDay).isNull()
        assertThat(state.current().changesToken).isNull()
        assertThat(sync.itemsToImport()).hasSize(5)
        sync.importHistory()
        assertThat(dao.hours).hasSize(1)
        assertThat(dao.sessions.keys).containsExactly("walk")
    }

    @Test
    fun `an interrupted import resumes at its cursor without rereading`() = runTest {
        val oldest = today.minusDays(30)
        source.oldest[HealthDataType.STEPS] = at(oldest, LocalTime.NOON)
        source.rateLimitOnStepCall = 3 // the third chunk hits the limit

        assertThat(sync.importHistory()).isEqualTo(FitnessSyncResult.RateLimited)
        val afterFirst = state.current()
        assertThat(afterFirst.importRateLimited).isTrue()
        assertThat(afterFirst.importDone).isFalse()
        assertThat(afterFirst.importCursorDay).isEqualTo(today.plusDays(1).minusDays(14).toEpochDay())
        assertThat(afterFirst.importCurrentType).isEqualTo("steps")
        val readBefore = source.stepRequests.size

        source.rateLimitOnStepCall = null
        assertThat(sync.importHistory()).isInstanceOf(FitnessSyncResult.Success::class.java)
        val resumedEnds = source.stepRequests.drop(readBefore).map { it.second }
        assertThat(resumedEnds.first()).isEqualTo(midnight(today.plusDays(1).minusDays(14)))
        assertThat(state.current().importDone).isTrue()
        assertThat(state.current().importRateLimited).isFalse()
    }

    @Test
    fun `a run stops at its read budget and the next run continues`() = runTest {
        source.oldest[HealthDataType.STEPS] = at(today.minusDays(30), LocalTime.NOON)

        assertThat(sync.importHistory(maxChunks = 2)).isEqualTo(FitnessSyncResult.Paused)
        assertThat(source.stepRequests).hasSize(2)
        assertThat(state.current().importDone).isFalse()
        assertThat(sync.itemsToImport()).hasSize(5)

        assertThat(sync.importHistory()).isInstanceOf(FitnessSyncResult.Success::class.java)
        assertThat(source.stepRequests[2].second).isEqualTo(midnight(today.plusDays(1).minusDays(14)))
        assertThat(state.current().importDone).isTrue()
    }

    @Test
    fun `an import started before per-type progress resumes every type at the shared cursor`() = runTest {
        val cursor = today.minusDays(13)
        store.edit {
            it[stringSetPreferencesKey("importing_items")] = setOf(
                "metric:steps",
                "activity:walking",
                "activity:hiking",
                "activity:biking",
                "activity:biking_stationary",
            )
            it[longPreferencesKey("import_cursor_day")] = cursor.toEpochDay()
            it[longPreferencesKey("import_floor_day")] = today.minusDays(20).toEpochDay()
        }

        sync.importHistory()

        assertThat(source.stepRequests.first().second).isEqualTo(midnight(cursor))
        assertThat(source.sessionRequests.first().second).isEqualTo(midnight(cursor))
        assertThat(source.sessionRequests.last().first).isEqualTo(midnight(today.minusDays(20)))
        assertThat(state.current().importDone).isTrue()
        assertThat(state.current().importedItems).hasSize(5)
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
        source.oldest[HealthDataType.STEPS] = at(today.minusDays(2), LocalTime.NOON)
        sync.importHistory()
        assertThat(state.current().importedItems).containsExactly("metric:steps")

        status.permissions = ALL
        source.oldest[HealthDataType.EXERCISE] = at(today.minusDays(9), LocalTime.NOON)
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

    @Test
    fun `a type whose permission went away stays pending and resumes later`() = runTest {
        source.oldest[HealthDataType.STEPS] = at(today.minusDays(3), LocalTime.NOON)
        source.oldest[HealthDataType.EXERCISE] = at(today.minusDays(30), LocalTime.NOON)
        source.rateLimitOnSessionCall = 2
        assertThat(sync.importHistory()).isEqualTo(FitnessSyncResult.RateLimited) // steps done, exercise halfway

        status.permissions = ALL.copy(exercise = false)
        assertThat(sync.importHistory()).isInstanceOf(FitnessSyncResult.Success::class.java)
        assertThat(state.current().importedItems).containsExactly("metric:steps")
        assertThat(sync.itemsToImport()).isEmpty()

        status.permissions = ALL
        source.rateLimitOnSessionCall = null
        assertThat(sync.itemsToImport()).hasSize(4)
        val before = source.sessionRequests.size
        sync.importHistory()
        // Resumes after the one exercise chunk that was read, not from today.
        assertThat(source.sessionRequests[before].second).isEqualTo(midnight(today.plusDays(1).minusDays(7)))
        assertThat(state.current().importedItems).hasSize(5)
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

    @Suppress("TooManyFunctions")
    private class FakeHealthData : HealthDataSource {
        val steps = sortedMapOf<Long, Double>()
        val sessions = mutableListOf<HealthSession>()
        val sessionSteps = mutableMapOf<String, Long>()
        val oldest = mutableMapOf<HealthDataType, Long>()
        val stepRequests = mutableListOf<Pair<Long, Long>>()
        val sessionRequests = mutableListOf<Pair<Long, Long>>()
        val calls = mutableListOf<String>()
        var rateLimitOnStepCall: Int? = null
        var rateLimitOnSessionCall: Int? = null
        var failSteps = false
        var failOldest = false
        var dropType: ActivityType? = null
        var changes: HealthChanges? = null
        val changesRead = mutableListOf<String>()
        var tokensIssued = 0

        @Suppress("ReturnCount")
        override suspend fun hourlySteps(fromMillis: Long, toMillis: Long): HealthRead<List<FitnessHour>> {
            stepRequests += fromMillis to toMillis
            calls += "steps"
            if (failSteps) return HealthRead.Failed(IllegalStateException("boom"))
            if (rateLimitOnStepCall == stepRequests.size) return HealthRead.RateLimited
            return HealthRead.Ok(
                steps.filterKeys { it in fromMillis until toMillis }.map { (start, value) ->
                    FitnessHour(FitnessMetric.STEPS, start, value)
                },
            )
        }

        override suspend fun sessions(
            fromMillis: Long,
            toMillis: Long,
            types: Set<ActivityType>,
        ): HealthRead<List<HealthSession>> {
            sessionRequests += fromMillis to toMillis
            calls += "sessions"
            if (rateLimitOnSessionCall == sessionRequests.size) return HealthRead.RateLimited
            return HealthRead.Ok(
                sessions.filter {
                    it.endMillis > fromMillis && it.startMillis < toMillis && it.type in types && it.type != dropType
                },
            )
        }

        override suspend fun stepsDuring(session: HealthSession): HealthRead<Long?> =
            HealthRead.Ok(sessionSteps[session.id])

        override suspend fun oldestRecordMillis(type: HealthDataType): HealthRead<Long?> =
            if (failOldest) HealthRead.Failed(IllegalStateException("probe")) else HealthRead.Ok(oldest[type])

        override suspend fun changesToken(types: Set<HealthDataType>): HealthRead<String> =
            HealthRead.Ok("token-${++tokensIssued}")

        override suspend fun changes(token: String): HealthRead<HealthChanges> {
            changesRead += token
            return HealthRead.Ok(changes ?: HealthChanges(emptyMap(), emptySet(), token, tokenExpired = false))
        }
    }

    @Suppress("TooManyFunctions")
    private class FakeFitnessDao : FitnessDao {
        val hours = linkedMapOf<Pair<String, Long>, FitnessHourEntity>()
        val sessions = linkedMapOf<String, ActivitySessionEntity>()
        val values = mutableListOf<ActivitySessionValueEntity>()
        private val cleared = mutableSetOf<String>()
        val otherTablesCleared get() = cleared.size == OTHER_TABLES
        private val changes = MutableStateFlow(0)

        override suspend fun upsertHours(hours: List<FitnessHourEntity>) {
            hours.forEach { this.hours[it.metric to it.startMs] = it }
            changes.value++
        }

        override fun observeHours(metric: String, fromMs: Long, toMs: Long): Flow<List<FitnessHourEntity>> =
            changes.map { hours.values.filter { it.metric == metric && it.startMs in fromMs until toMs } }

        override suspend fun latestHourStart(): Long? = hours.values.maxOfOrNull { it.startMs }
        override suspend fun latestHourStart(metric: String): Long? =
            hours.values.filter { it.metric == metric }.maxOfOrNull { it.startMs }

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

        override suspend fun deleteExerciseSegments() {
            cleared += "segments"
        }

        override suspend fun deleteExerciseLaps() {
            cleared += "laps"
        }

        override suspend fun deleteExerciseRoutePoints() {
            cleared += "route"
        }

        override suspend fun deleteHealthRecordValues() {
            cleared += "record_values"
        }

        override suspend fun deleteHealthRecordRows() {
            cleared += "records"
        }

        override suspend fun deleteSleepStages() {
            cleared += "stages"
        }

        override suspend fun deleteSleepSessions() {
            cleared += "sleep"
        }

        private companion object {
            const val OTHER_TABLES = 7
        }
    }

    private companion object {
        val ALL = HealthPermissionState(steps = true, exercise = true, history = true, background = true)
    }
}
