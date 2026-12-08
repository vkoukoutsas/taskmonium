package com.vkoukoutsas.taskmonium.core.data.fitness

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseLapEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseRoutePointEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseSegmentEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepSessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepStageEntity
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthChanges
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthConnectStatus
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthLap
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRead
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRecordData
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRoutePoint
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthSegment
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthSession
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthSleep
import com.vkoukoutsas.taskmonium.core.healthconnect.HourValue
import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.model.SleepStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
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

    private var zone: ZoneId = ZoneId.of("Europe/Berlin")
    private val today: LocalDate = LocalDate.of(2026, 12, 2)
    private val time = object : TimeSource {
        var now = at(today, LocalTime.of(15, 0))
        override fun nowMillis() = now
        override fun zone(): ZoneId = this@HealthConnectSyncTest.zone
    }
    private val source = FakeHealthData()
    private val status = FakeStatus()
    private val dao = FakeHealthStore()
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
            CatalogImporter.all(source, dao, time),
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

    /** HCD-07/10: every type, with segments, laps, a readable route and values from the session's own app. */
    @Test
    fun `every exercise type is stored with its details`() = runTest {
        status.permissions = ALL.copy(otherTypes = setOf(HealthDataType.DISTANCE))
        val start = at(today, LocalTime.of(7, 0))
        source.sessions += health("run", start, start + 40 * MINUTE, ActivityType.WALKING).copy(
            hcType = 56,
            activityKey = "running",
            segments = listOf(HealthSegment(start, start + 5 * MINUTE, 58, 0)),
            laps = listOf(HealthLap(start, start + 20 * MINUTE, 4000.0)),
            route = listOf(HealthRoutePoint(start, 52.5, 13.4, 34.0, 3.0, null)),
            hasRoute = true,
        )
        source.sessions += health("swim", start + HOUR, start + 2 * HOUR, ActivityType.WALKING)
            .copy(hcType = 74, activityKey = "swimming_pool", hasRoute = true) // route behind consent: none read
        source.sessionValues["run"] = mapOf("steps" to 5200.0, "distance_m" to 8000.0, "heart_rate_bpm_avg" to 150.0)

        sync.catchUp()

        assertThat(dao.sessions.getValue("run").activity).isEqualTo("running")
        assertThat(dao.sessions.getValue("swim").activity).isEqualTo("swimming_pool")
        // Only the readable types are asked for: steps and distance here, not heart rate.
        assertThat(source.valueRequests.getValue("run")).containsExactly(
            HealthDataType.STEPS,
            HealthDataType.EXERCISE,
            HealthDataType.DISTANCE,
        )
        assertThat(dao.values.filter { it.sessionId == "run" }.map { it.metric })
            .containsExactly("steps", "distance_m", "heart_rate_bpm_avg")
        assertThat(dao.segments.single().segmentType).isEqualTo(58)
        assertThat(dao.laps.single().lengthM).isEqualTo(4000.0)
        assertThat(dao.routes.getValue("run").single().latitude).isEqualTo(52.5)
        assertThat(dao.routes).doesNotContainKey("swim")
        assertThat(dao.sessions.getValue("swim").hasRoute).isTrue()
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
    fun `a type Health Connect rejects does not hold back the other types`() = runTest {
        val walk = at(today, LocalTime.of(8, 0))
        source.sessions += health("walk", walk, walk + HOUR, ActivityType.WALKING)
        source.failSteps = true

        assertThat(sync.catchUp()).isInstanceOf(FitnessSyncResult.Failed::class.java)

        assertThat(dao.sessions).containsKey("walk")
        assertThat(state.current().lastSyncFailed).isTrue()
        assertThat(state.current().changesToken).isNull() // the failed type sees the same changes next time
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
        // SYNC-01: the token names no exercise change, and today's full read is done: exercise is not read.
        assertThat(source.sessionRequests).isEmpty()
        assertThat(state.current().changesToken).isEqualTo("token-next")
    }

    @Test
    fun `with a trusted token and nothing changed no type is read until the daily re-read`() = runTest {
        sync.catchUp() // full read, takes the first token
        assertThat(state.current().lastFullReadAt).isEqualTo(time.now)

        source.changes = HealthChanges(emptyMap(), emptySet(), "token-next", false)
        source.stepRequests.clear()
        source.sessionRequests.clear()
        time.now = at(today, LocalTime.of(23, 0))
        assertThat(sync.catchUp()).isInstanceOf(FitnessSyncResult.Success::class.java)
        assertThat(source.stepRequests).isEmpty()
        assertThat(source.sessionRequests).isEmpty()
        assertThat(state.current().changesToken).isEqualTo("token-next")
        assertThat(state.current().lastSyncAt).isEqualTo(time.now)

        // Before 06:00 the next day the last full read still counts; from 06:00 everything is read again.
        time.now = at(today.plusDays(1), LocalTime.of(5, 59))
        sync.catchUp()
        assertThat(source.stepRequests).isEmpty()
        time.now = at(today.plusDays(1), LocalTime.of(6, 0))
        sync.catchUp()
        assertThat(source.stepRequests.first().first).isEqualTo(midnight(today))
        assertThat(source.sessionRequests.single().first).isEqualTo(midnight(today))
        assertThat(state.current().lastFullReadAt).isEqualTo(time.now)
    }

    @Test
    fun `the daily re-read is due once per day from 06 00`() {
        val zone = ZoneId.of("Europe/Berlin")
        val dec2at6 = at(today, LocalTime.of(6, 0))
        assertThat(HealthConnectSync.dailyReadDue(null, dec2at6, zone)).isTrue()
        assertThat(HealthConnectSync.dailyReadDue(dec2at6 - 1, dec2at6, zone)).isTrue()
        assertThat(HealthConnectSync.dailyReadDue(dec2at6, at(today, LocalTime.of(23, 59)), zone)).isFalse()
        val dec3at5 = at(today.plusDays(1), LocalTime.of(5, 0))
        assertThat(HealthConnectSync.dailyReadDue(dec2at6, dec3at5, zone)).isFalse()
        assertThat(HealthConnectSync.dailyReadDue(at(today, LocalTime.of(5, 0)), dec3at5, zone)).isTrue()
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
    fun `expanding permissions drains pending changes from the old token before replacing it`() = runTest {
        status.permissions = ALL.copy(exercise = false)
        sync.catchUp()
        assertThat(state.current().changesToken).isEqualTo("token-1")
        assertThat(state.current().changesTypes).containsExactly("steps")

        val walk = at(today.minusDays(2), LocalTime.of(8, 0))
        dao.sessions["walk"] = sessionEntity("walk", walk, walk + HOUR)
        val edited = at(today.minusDays(10), LocalTime.of(9, 0))
        source.changes = HealthChanges(mapOf(HealthDataType.STEPS to edited), setOf("walk"), "ignored", false)
        source.stepRequests.clear()

        status.permissions = ALL
        sync.catchUp()

        assertThat(source.changesRead).containsExactly("token-1")
        assertThat(dao.deleted).containsExactly("walk", time.now)
        // HCD-13: the deleted record names no type, so hourly metrics are read again for DELETION_REREAD_DAYS.
        val reread = today.minusDays(HealthConnectSync.DELETION_REREAD_DAYS)
        assertThat(source.stepRequests.first().first).isEqualTo(midnight(reread))
        assertThat(state.current().changesToken).isEqualTo("token-2")
        assertThat(state.current().changesTypes).containsExactly("steps", "exercise")
    }

    @Test
    fun `saved changes token is preserved when reading changes fails or is rate limited`() = runTest {
        sync.catchUp()
        assertThat(state.current().changesToken).isEqualTo("token-1")

        source.changesResult = HealthRead.Failed(IllegalStateException("hc"))
        assertThat(sync.catchUp()).isInstanceOf(FitnessSyncResult.Success::class.java)
        assertThat(state.current().changesToken).isEqualTo("token-1")
        assertThat(source.tokensIssued).isEqualTo(1)

        source.changesResult = HealthRead.RateLimited
        assertThat(sync.catchUp()).isInstanceOf(FitnessSyncResult.Success::class.java)
        assertThat(state.current().changesToken).isEqualTo("token-1")
        assertThat(source.tokensIssued).isEqualTo(1)
    }

    @Test
    fun `when draining an old token on permission expansion hits rate limit the old token is kept`() = runTest {
        state.setChangesToken("old", setOf("steps"))
        source.changesResult = HealthRead.RateLimited

        sync.catchUp()

        assertThat(source.changesRead).containsExactly("old")
        assertThat(state.current().changesToken).isEqualTo("old")
        assertThat(state.current().changesTypes).containsExactly("steps")
    }

    @Test
    fun `when a shrunk permission token loses permission a fresh token is issued`() = runTest {
        state.setChangesToken("old", setOf("steps", "exercise"))
        status.permissions = ALL.copy(exercise = false)
        source.changesResult = HealthRead.NoPermission

        sync.catchUp()

        assertThat(source.changesRead).containsExactly("old")
        assertThat(state.current().changesToken).isEqualTo("token-1")
        assertThat(state.current().changesTypes).containsExactly("steps")
    }

    // ---- History import (FIT-06, HCD-03) ----

    @Test
    fun `import goes newest first back to the oldest record and marks every item imported`() = runTest {
        val oldest = today.minusDays(20)
        source.steps[at(oldest, LocalTime.of(10, 0))] = 800.0
        source.steps[at(today.minusDays(10), LocalTime.of(10, 0))] = 900.0
        source.steps[at(today, LocalTime.of(10, 0))] = 100.0
        source.oldest[HealthDataType.STEPS] = at(oldest, LocalTime.of(10, 0))

        assertThat(sync.itemsToImport()).hasSize(6) // steps + 4 activity types + exercise:all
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

    @Test
    fun `a type that fails stays pending while the next types are imported`() = runTest {
        source.oldest[HealthDataType.STEPS] = at(today.minusDays(3), LocalTime.NOON)
        source.oldest[HealthDataType.EXERCISE] = at(today.minusDays(3), LocalTime.NOON)
        source.failSteps = true

        assertThat(sync.importHistory()).isInstanceOf(FitnessSyncResult.Failed::class.java)
        assertThat(source.sessionRequests).isNotEmpty()
        assertThat(state.current().importedItems).contains("exercise:all")
        assertThat(state.current().importedItems).doesNotContain("metric:steps")
        assertThat(state.current().importDone).isFalse()

        source.failSteps = false
        assertThat(sync.importHistory()).isInstanceOf(FitnessSyncResult.Success::class.java)
        assertThat(state.current().importedItems).contains("metric:steps")
        assertThat(sync.itemsToImport()).isEmpty()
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
        assertThat(dao.everythingDeleted).isTrue()
        assertThat(state.current().importDone).isFalse()
        assertThat(state.current().importCursorDay).isNull()
        assertThat(state.current().changesToken).isNull()
        assertThat(sync.itemsToImport()).hasSize(6)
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
        assertThat(sync.itemsToImport()).hasSize(6)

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
        // HCD-07: the exercise history is read once more for every type and the new details.
        assertThat(sync.itemsToImport()).containsExactly(HealthDataType.EXERCISE_ALL_ITEM)
    }

    @Test
    fun `nothing in Health Connect finishes the import at once`() = runTest {
        assertThat(sync.importHistory()).isEqualTo(FitnessSyncResult.Success(0, 0))
        assertThat(source.stepRequests).isEmpty()
        assertThat(state.current().importDone).isTrue()
    }

    @Test
    fun `an unknown oldest record stops after a run of empty chunks`() = runTest {
        zone = ZoneId.of("UTC") // a DST change inside the 13 chunks would add a request for the odd hour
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
        assertThat(sync.itemsToImport()).hasSize(5)
        val before = source.sessionRequests.size
        sync.importHistory()
        // Resumes after the one exercise chunk that was read, not from today.
        assertThat(source.sessionRequests[before].second).isEqualTo(midnight(today.plusDays(1).minusDays(7)))
        assertThat(state.current().importedItems).hasSize(6)
    }

    // ---- Other types (HCD-04..09) ----

    @Test
    fun `hourly metrics, nights with stages and records go to their own tables`() = runTest {
        status.permissions = ALL.copy(
            otherTypes = setOf(HealthDataType.SLEEP, HealthDataType.WEIGHT, HealthDataType.HEART_RATE),
        )
        val night = at(today, LocalTime.of(0, 30))
        source.hours[HealthDataType.HEART_RATE] = listOf(
            HourValue("heart_rate_bpm_avg", night, 58.0),
            HourValue("heart_rate_count", night, 60.0),
        )
        source.nights += sleep("n1", night, night + 7 * HOUR)
        source.records[HealthDataType.WEIGHT] = listOf(record("w1", HealthDataType.WEIGHT, mapOf("weight_kg" to 71.5)))
        source.records[HealthDataType.HEART_RATE] =
            listOf(record("hr1", HealthDataType.HEART_RATE, mapOf("bpm_avg" to 58.0, "sample_count" to 3600.0)))

        val result = sync.catchUp()

        assertThat(result).isInstanceOf(FitnessSyncResult.Success::class.java)
        assertThat(dao.hours.keys.map { it.first }).containsAtLeast("heart_rate_bpm_avg", "heart_rate_count")
        assertThat(dao.nights.keys).containsExactly("n1")
        assertThat(dao.stages.map { it.stage }).containsExactly(4, 1).inOrder()
        assertThat(dao.records.keys).containsExactly("w1", "hr1")
        // H1: a heart-rate series of 3600 samples is a fixed handful of values, not a row per sample.
        assertThat(dao.recordValues.filter { it.recordId == "hr1" }).hasSize(2)
        assertThat(dao.sensitive).isEmpty()
    }

    /** HCD-09: cycle tracking goes to the separate database only. */
    @Test
    fun `cycle tracking is stored in the sensitive database only`() = runTest {
        status.permissions = ALL.copy(otherTypes = setOf(HealthDataType.MENSTRUATION_FLOW))
        source.records[HealthDataType.MENSTRUATION_FLOW] =
            listOf(record("f1", HealthDataType.MENSTRUATION_FLOW, mapOf("flow" to 2.0)))

        sync.catchUp()

        assertThat(dao.sensitive.keys).containsExactly("f1")
        assertThat(dao.sensitiveValues.single().numValue).isEqualTo(2.0)
        assertThat(dao.records).isEmpty()
        assertThat(sync.itemsToImport()).contains("record:menstruation_flow")
    }

    // ---- Deletions in Health Connect (HCD-13, H5) ----

    @Test
    fun `a deletion in Health Connect marks the row and rereads a month of hours`() = runTest {
        val walk = at(today.minusDays(2), LocalTime.of(8, 0))
        dao.sessions["walk"] = sessionEntity("walk", walk, walk + HOUR)
        sync.catchUp()
        source.changes = HealthChanges(emptyMap(), setOf("walk", "unknown"), "token-next", false)
        source.stepRequests.clear()
        source.sessionRequests.clear()

        sync.catchUp()

        assertThat(dao.deleted).containsExactly("walk", time.now)
        assertThat(dao.sessions).containsKey("walk") // kept, only hidden
        assertThat(source.stepRequests.first().first).isEqualTo(midnight(today.minusDays(30)))
        // Exercise has an hourly metric too (exercise_ms), so it is read again as well.
        assertThat(source.sessionRequests.single().first).isEqualTo(midnight(today.minusDays(30)))
        assertThat(state.current().changesToken).isEqualTo("token-next")
    }

    @Test
    fun `deletions wait for a run in which every type was stored`() = runTest {
        sync.catchUp()
        source.changes = HealthChanges(emptyMap(), setOf("walk"), "token-next", false)
        source.failSteps = true
        sync.catchUp()
        assertThat(dao.deleted).isEmpty()
        assertThat(state.current().changesToken).isEqualTo("token-1")
    }

    @Test
    fun `a record restored in Health Connect is shown again`() = runTest {
        val walk = at(today, LocalTime.of(8, 0))
        dao.sessions["walk"] = sessionEntity("walk", walk, walk + HOUR).copy(deletedInHcMs = 1L)
        source.sessions += health("walk", walk, walk + HOUR, ActivityType.WALKING)
        sync.catchUp()
        assertThat(dao.sessions.getValue("walk").deletedInHcMs).isNull()
    }

    // ---- REV-06: late permissions, UTC-aligned hours, zero-length & failing sessions ----

    @Test
    fun `granting history permission later re-triggers historical backfill`() = runTest {
        status.permissions = ALL.copy(history = false)
        val recent = at(today.minusDays(5), LocalTime.of(10, 0))
        val ancient = at(today.minusDays(60), LocalTime.of(10, 0))
        source.steps[recent] = 500.0
        source.oldest[HealthDataType.STEPS] = recent
        sync.importHistory()
        assertThat(sync.itemsToImport()).isEmpty()
        assertThat(state.current().importDone).isTrue()
        assertThat(state.current().historyGranted).isFalse()

        status.permissions = ALL.copy(history = true)
        source.steps[ancient] = 1200.0
        source.oldest[HealthDataType.STEPS] = ancient
        assertThat(sync.itemsToImport()).contains("metric:steps")

        sync.importHistory()
        assertThat(dao.hours.keys).containsAtLeast("steps" to recent, "steps" to ancient)
        assertThat(state.current().historyGranted).isTrue()
        assertThat(sync.itemsToImport()).isEmpty()
    }

    @Test
    fun `granting exercise routes later re-imports only exercise without rereading steps`() = runTest {
        status.permissions = ALL.copy(routes = false)
        val day = at(today.minusDays(4), LocalTime.of(8, 0))
        source.steps[day] = 400.0
        source.oldest[HealthDataType.STEPS] = day
        source.oldest[HealthDataType.EXERCISE] = day
        source.sessions += health("run", day, day + HOUR, ActivityType.WALKING).copy(hasRoute = true, route = null)

        sync.importHistory()
        assertThat(dao.routes).isEmpty()
        assertThat(state.current().routesGranted).isFalse()
        val stepCallsBefore = source.stepRequests.size

        status.permissions = ALL.copy(routes = true)
        source.sessions.clear()
        source.sessions += health("run", day, day + HOUR, ActivityType.WALKING).copy(
            hasRoute = true,
            route = listOf(HealthRoutePoint(day, 52.5, 13.4, null, null, null)),
        )
        assertThat(sync.itemsToImport()).containsExactlyElementsIn(HealthDataType.EXERCISE.itemKeys)

        sync.importHistory()
        assertThat(source.stepRequests).hasSize(stepCallsBefore)
        assertThat(dao.routes.getValue("run")).hasSize(1)
        assertThat(state.current().routesGranted).isTrue()
        assertThat(sync.itemsToImport()).isEmpty()
    }

    @Test
    fun `granting exercise routes mid-import resets exercise cursor to read recent routes`() = runTest {
        status.permissions = ALL.copy(routes = false)
        source.oldest[HealthDataType.STEPS] = at(today.minusDays(2), LocalTime.NOON)
        source.oldest[HealthDataType.EXERCISE] = at(today.minusDays(20), LocalTime.NOON)
        source.rateLimitOnSessionCall = 2
        assertThat(sync.importHistory()).isEqualTo(FitnessSyncResult.RateLimited)

        status.permissions = ALL.copy(routes = true)
        source.rateLimitOnSessionCall = null
        val before = source.sessionRequests.size
        sync.importHistory()

        // The newest chunk ends at now, never in the future.
        assertThat(source.sessionRequests[before].second).isEqualTo(time.now)
    }

    @Test
    fun `hourly aggregate buckets stay aligned to UTC whole hours in half-hour time zones`() = runTest {
        zone = ZoneId.of("Asia/Kolkata")
        time.now = at(today, LocalTime.of(15, 0))
        source.oldest[HealthDataType.STEPS] = at(today.minusDays(10), LocalTime.of(10, 0))

        sync.importHistory()
        sync.catchUp()

        assertThat(source.stepRequests).isNotEmpty()
        source.stepRequests.forEach { (from, to) ->
            assertThat(from % HOUR).isEqualTo(0L)
            assertThat(to).isGreaterThan(from)
        }
    }

    @Test
    fun `zero-length exercise session is stored without dropping the chunk`() = runTest {
        val t = at(today, LocalTime.of(8, 0))
        source.sessions += health("zero", t, t, ActivityType.WALKING)
        source.sessions += health("normal", t + HOUR, t + 2 * HOUR, ActivityType.WALKING)
        source.sessionSteps["normal"] = 2500

        val result = sync.catchUp()

        assertThat(result).isInstanceOf(FitnessSyncResult.Success::class.java)
        assertThat(dao.sessions.keys).containsExactly("zero", "normal")
        assertThat(source.valueRequests).doesNotContainKey("zero")
        assertThat(dao.values.single()).isEqualTo(ActivitySessionValueEntity("normal", "steps", 2500.0))
    }

    @Test
    fun `per-session rate limit persists sessions already resolved in the 7-day chunk`() = runTest {
        val t = at(today, LocalTime.of(8, 0))
        source.oldest[HealthDataType.EXERCISE] = t
        source.sessions += health("s1", t, t + MINUTE, ActivityType.WALKING)
        source.sessions += health("s2", t + HOUR, t + HOUR + MINUTE, ActivityType.WALKING)
        source.sessions += health("s3", t + 2 * HOUR, t + 2 * HOUR + MINUTE, ActivityType.WALKING)
        source.sessionSteps["s1"] = 100
        source.sessionSteps["s2"] = 200
        source.sessionSteps["s3"] = 300
        source.rateLimitSessionValueId = "s2"

        val first = sync.importHistory()

        assertThat(first).isEqualTo(FitnessSyncResult.RateLimited)
        assertThat(dao.sessions.keys).containsExactly("s1")
        assertThat(state.current().importedItems).doesNotContain(HealthDataType.EXERCISE_ALL_ITEM)

        source.rateLimitSessionValueId = null
        val second = sync.importHistory()

        assertThat(second).isInstanceOf(FitnessSyncResult.Success::class.java)
        assertThat(dao.sessions.keys).containsExactly("s1", "s2", "s3")
        assertThat(state.current().importedItems).contains(HealthDataType.EXERCISE_ALL_ITEM)
    }

    @Test
    fun `per-session failure keeps healthy sessions in chunk and preserves failing session values`() = runTest {
        val t = at(today, LocalTime.of(8, 0))
        dao.sessions["s2"] = sessionEntity("s2", t + HOUR, t + HOUR + MINUTE)
        dao.values += ActivitySessionValueEntity("s2", "steps", 999.0)
        source.sessions += health("s1", t, t + MINUTE, ActivityType.WALKING)
        source.sessions += health("s2", t + HOUR, t + HOUR + MINUTE, ActivityType.WALKING)
        source.sessions += health("s3", t + 2 * HOUR, t + 2 * HOUR + MINUTE, ActivityType.WALKING)
        source.sessionSteps["s1"] = 100
        source.sessionSteps["s3"] = 300
        source.failSessionValueId = "s2"

        val result = sync.catchUp()

        assertThat(result).isInstanceOf(FitnessSyncResult.Failed::class.java)
        assertThat(dao.sessions.keys).containsExactly("s1", "s2", "s3")
        assertThat(dao.values).containsExactly(
            ActivitySessionValueEntity("s2", "steps", 999.0),
            ActivitySessionValueEntity("s1", "steps", 100.0),
            ActivitySessionValueEntity("s3", "steps", 300.0),
        )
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
        activityKey = type.key,
        title = null,
        sourcePackage = "com.watch",
        recordingMethod = null,
        activeMillis = end - start,
        lastModifiedMillis = 0,
    )

    private fun sleep(id: String, start: Long, end: Long) = HealthSleep(
        id = id,
        startMillis = start,
        endMillis = end,
        startZoneOffsetSeconds = 3600,
        endZoneOffsetSeconds = 3600,
        title = null,
        notes = null,
        sourcePackage = "com.watch",
        recordingMethod = null,
        deviceType = null,
        lastModifiedMillis = 0,
        stages = listOf(SleepStage(start, start + HOUR, 4), SleepStage(start + HOUR, end, 1)),
    )

    private fun record(id: String, type: HealthDataType, numbers: Map<String, Double>) = HealthRecordData(
        id = id,
        type = type,
        startMillis = at(today, LocalTime.of(7, 0)),
        endMillis = at(today, LocalTime.of(7, 0)),
        startZoneOffsetSeconds = 3600,
        endZoneOffsetSeconds = 3600,
        sourcePackage = "com.scale",
        recordingMethod = null,
        deviceType = null,
        lastModifiedMillis = 0,
        numbers = numbers,
    )

    private class FakeStatus : HealthConnectStatus {
        var availability = HealthAvailability.AVAILABLE
        var permissions = ALL
        override fun availability() = availability
        override suspend fun permissions() = permissions
        override suspend fun revokeAll() {
            permissions = HealthPermissionState.NONE
        }
        override fun declaredTypes() = HealthDataType.entries.toSet()
        override fun routesDeclared() = true
    }

    @Suppress("TooManyFunctions")
    private class FakeHealthData : HealthDataSource {
        val steps = sortedMapOf<Long, Double>()
        val hours = mutableMapOf<HealthDataType, List<HourValue>>()
        val sessions = mutableListOf<HealthSession>()
        val sessionSteps = mutableMapOf<String, Long>()
        val sessionValues = mutableMapOf<String, Map<String, Double>>()
        val valueRequests = mutableMapOf<String, Set<HealthDataType>>()
        val nights = mutableListOf<HealthSleep>()
        val records = mutableMapOf<HealthDataType, List<HealthRecordData>>()
        val oldest = mutableMapOf<HealthDataType, Long>()
        val stepRequests = mutableListOf<Pair<Long, Long>>()
        val sessionRequests = mutableListOf<Pair<Long, Long>>()
        val calls = mutableListOf<String>()
        var rateLimitOnStepCall: Int? = null
        var rateLimitOnSessionCall: Int? = null
        var rateLimitSessionValueId: String? = null
        var failSessionValueId: String? = null
        var failSteps = false
        var failOldest = false
        var changes: HealthChanges? = null
        var changesResult: HealthRead<HealthChanges>? = null
        val changesRead = mutableListOf<String>()
        var tokensIssued = 0

        @Suppress("ReturnCount")
        override suspend fun hourly(
            type: HealthDataType,
            fromMillis: Long,
            toMillis: Long,
        ): HealthRead<List<HourValue>> {
            if (type != HealthDataType.STEPS) {
                calls += "hours:${type.key}"
                return HealthRead.Ok(hours[type].orEmpty().filter { it.startMillis in fromMillis until toMillis })
            }
            stepRequests += fromMillis to toMillis
            calls += "steps"
            if (failSteps) return HealthRead.Failed(IllegalStateException("boom"))
            if (rateLimitOnStepCall == stepRequests.size) return HealthRead.RateLimited
            return HealthRead.Ok(
                steps.filterKeys { it in fromMillis until toMillis }.map { (start, value) ->
                    HourValue("steps", start, value)
                },
            )
        }

        override suspend fun sessions(fromMillis: Long, toMillis: Long): HealthRead<List<HealthSession>> {
            sessionRequests += fromMillis to toMillis
            calls += "sessions"
            if (rateLimitOnSessionCall == sessionRequests.size) return HealthRead.RateLimited
            return HealthRead.Ok(sessions.filter { it.endMillis > fromMillis && it.startMillis < toMillis })
        }

        @Suppress("ReturnCount")
        override suspend fun sessionValues(
            session: HealthSession,
            readable: Set<HealthDataType>,
        ): HealthRead<Map<String, Double>> {
            if (session.id == rateLimitSessionValueId) return HealthRead.RateLimited
            if (session.id == failSessionValueId) return HealthRead.Failed(IllegalStateException("session boom"))
            valueRequests[session.id] = readable
            val steps = sessionSteps[session.id]?.let { mapOf("steps" to it.toDouble()) }.orEmpty()
            return HealthRead.Ok(steps + sessionValues[session.id].orEmpty())
        }

        override suspend fun records(
            type: HealthDataType,
            fromMillis: Long,
            toMillis: Long,
        ): HealthRead<List<HealthRecordData>> =
            HealthRead.Ok(records[type].orEmpty().filter { it.startMillis in fromMillis until toMillis })

        override suspend fun sleep(fromMillis: Long, toMillis: Long): HealthRead<List<HealthSleep>> =
            HealthRead.Ok(nights.filter { it.endMillis > fromMillis && it.startMillis < toMillis })

        override suspend fun oldestRecordMillis(type: HealthDataType): HealthRead<Long?> =
            if (failOldest) HealthRead.Failed(IllegalStateException("probe")) else HealthRead.Ok(oldest[type])

        override suspend fun changesToken(types: Set<HealthDataType>): HealthRead<String> =
            HealthRead.Ok("token-${++tokensIssued}")

        override suspend fun changes(token: String): HealthRead<HealthChanges> {
            changesRead += token
            changesResult?.let { return it }
            return HealthRead.Ok(changes ?: HealthChanges(emptyMap(), emptySet(), token, tokenExpired = false))
        }
    }

    @Suppress("TooManyFunctions")
    private class FakeHealthStore : HealthStore {
        val hours = linkedMapOf<Pair<String, Long>, FitnessHourEntity>()
        val sessions = linkedMapOf<String, ActivitySessionEntity>()
        val values = mutableListOf<ActivitySessionValueEntity>()
        val segments = mutableListOf<ExerciseSegmentEntity>()
        val laps = mutableListOf<ExerciseLapEntity>()
        val routes = mutableMapOf<String, List<ExerciseRoutePointEntity>>()
        val nights = linkedMapOf<String, SleepSessionEntity>()
        val stages = mutableListOf<SleepStageEntity>()
        val records = linkedMapOf<String, HealthRecordEntity>()
        val recordValues = mutableListOf<HealthRecordValueEntity>()
        val sensitive = linkedMapOf<String, SensitiveRecordEntity>()
        val sensitiveValues = mutableListOf<SensitiveRecordValueEntity>()
        val deleted = linkedMapOf<String, Long>()
        var everythingDeleted = false

        override suspend fun latestHourStart(metric: String): Long? =
            hours.values.filter { it.metric == metric }.maxOfOrNull { it.startMs }

        override suspend fun upsertHours(hours: List<FitnessHourEntity>) {
            hours.forEach { this.hours[it.metric to it.startMs] = it }
        }

        override suspend fun latestSessionEnd(): Long? = sessions.values.maxOfOrNull { it.endMs }

        override suspend fun upsertExercise(rows: List<ExerciseRows>) {
            rows.forEach { row ->
                val id = row.session.hcId
                sessions[id] = row.session
                values.removeAll { it.sessionId == id }
                values += row.values
                segments.removeAll { it.sessionId == id }
                segments += row.segments
                laps.removeAll { it.sessionId == id }
                laps += row.laps
                row.route?.let { routes[id] = it }
            }
        }

        override suspend fun latestSleepEnd(): Long? = nights.values.maxOfOrNull { it.endMs }

        override suspend fun upsertSleep(sessions: List<SleepSessionEntity>, stages: List<SleepStageEntity>) {
            sessions.forEach { nights[it.hcId] = it }
            this.stages.removeAll { old -> sessions.any { it.hcId == old.sessionId } }
            this.stages += stages
        }

        override suspend fun latestRecordStart(recordType: String): Long? =
            records.values.filter { it.recordType == recordType }.maxOfOrNull { it.startMs }

        override suspend fun upsertRecords(records: List<HealthRecordEntity>, values: List<HealthRecordValueEntity>) {
            records.forEach { this.records[it.hcId] = it }
            recordValues.removeAll { old -> records.any { it.hcId == old.recordId } }
            recordValues += values
        }

        override suspend fun latestSensitiveStart(recordType: String): Long? =
            sensitive.values.filter { it.recordType == recordType }.maxOfOrNull { it.startMs }

        override suspend fun upsertSensitive(
            records: List<SensitiveRecordEntity>,
            values: List<SensitiveRecordValueEntity>,
        ) {
            records.forEach { sensitive[it.hcId] = it }
            sensitiveValues.removeAll { old -> records.any { it.hcId == old.recordId } }
            sensitiveValues += values
        }

        override suspend fun markDeleted(ids: Set<String>, atMs: Long): Int {
            ids.filter { it in sessions || it in records || it in nights || it in sensitive }.forEach { id ->
                deleted[id] = atMs
                sessions[id]?.let { sessions[id] = it.copy(deletedInHcMs = atMs) }
            }
            return deleted.size
        }

        override suspend fun deleteAll() {
            hours.clear()
            sessions.clear()
            values.clear()
            segments.clear()
            laps.clear()
            routes.clear()
            nights.clear()
            stages.clear()
            records.clear()
            recordValues.clear()
            sensitive.clear()
            sensitiveValues.clear()
            everythingDeleted = true
        }
    }

    private companion object {
        val ALL = HealthPermissionState(steps = true, exercise = true, history = true, background = true)
        const val MINUTE = 60_000L
        const val HOUR = 3_600_000L
    }
}
