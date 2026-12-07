package com.vkoukoutsas.taskmonium.core.data.ingest

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.OfflineFirstUsageRepository
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.database.dao.DeviceDao
import com.vkoukoutsas.taskmonium.core.database.dao.PrivacyDao
import com.vkoukoutsas.taskmonium.core.database.dao.UnlockEventDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.database.entity.TrackingPolicyEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UnlockEventEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.AppDayUsageRow
import com.vkoukoutsas.taskmonium.core.database.model.DayBoundsRow
import com.vkoukoutsas.taskmonium.core.database.model.RangeTotalRow
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.SystemAppCategory
import com.vkoukoutsas.taskmonium.core.usagestats.InstalledAppInfo
import com.vkoukoutsas.taskmonium.core.usagestats.InstalledAppsDataSource
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.ACTIVITY_PAUSED
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.ACTIVITY_RESUMED
import com.vkoukoutsas.taskmonium.core.usagestats.RawUsageEvent
import com.vkoukoutsas.taskmonium.core.usagestats.UsageAccessChecker
import com.vkoukoutsas.taskmonium.core.usagestats.UsageEventsDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * TRK-05: the real [UsageIngestor] end to end, with a fake OS (event log, usage access, installed apps), in-memory
 * DAO fakes and a real file-backed DataStore for the checkpoint. The fake DAOs implement Room's DAO interfaces, so the
 * interfaces' own default methods (`replaceFromDay`, `upsertMetadata`) are the code under test; the SQL itself is
 * covered by the instrumented UsageSessionDaoTest.
 */
class UsageIngestorTest {

    @get:Rule val tmp = TemporaryFolder()

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 11, 30)
    private val dataStoreScope = CoroutineScope(SupervisorJob())

    private val os = FakeOs()
    private val sessionDao = FakeUsageSessionDao()
    private val appDao = FakeAppDao()
    private val unlocks = FakeUnlockEventDao()
    private val clock = FakeTimeSource(zone, at(today, 12, 0))
    private val policies = FakePolicies()
    private var checkpointFiles = 0
    private var checkpoint = newCheckpoint()

    /** A fresh, empty ingestion DataStore: what a restored or transferred installation starts with. */
    private fun newCheckpoint() = IngestionCheckpointDataSource(
        PreferenceDataStoreFactory.create(scope = dataStoreScope) {
            tmp.newFile("ingestion-${checkpointFiles++}.preferences_pb")
        },
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun ingestor(timeSource: TimeSource = clock) = UsageIngestor(
        eventsDataSource = os,
        usageAccessChecker = os,
        installedApps = os,
        sessionDao = sessionDao,
        appDao = appDao,
        checkpoint = checkpoint,
        policies = policies,
        unlocks = unlocks,
        timeSource = timeSource,
        defaultDispatcher = UnconfinedTestDispatcher(),
    )

    @After
    fun tearDown() = dataStoreScope.cancel()

    @Test
    fun `first run stores sessions, app metadata and the checkpoint`() = runTest {
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        os.use("video", from = at(today, 10, 0), to = at(today, 10, 45))

        val result = ingestor().ingest()

        assertThat(result).isEqualTo(IngestResult.Success(2))
        assertThat(sessionDao.minutesPerPackage()).containsExactly("chat", 30L, "video", 45L)
        assertThat(appDao.rows.keys).containsExactly("chat", "video")
        assertThat(checkpoint.lastIngestedAtNow()).isEqualTo(clock.now)
    }

    @Test
    fun `TRK-06 unlocks are stored once each, however often the log is read`() = runTest {
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        os.events += RawUsageEvent(at(today, 8, 59), RawEventType.KEYGUARD_HIDDEN)
        os.events += RawUsageEvent(at(today, 9, 40), RawEventType.KEYGUARD_SHOWN)
        os.events += RawUsageEvent(at(today, 9, 50), RawEventType.KEYGUARD_HIDDEN)
        os.events.sortBy { it.timestampMillis }
        val ingestor = ingestor()

        ingestor.ingest()
        ingestor.ingest()

        assertThat(unlocks.stored).containsExactly(at(today, 8, 59), at(today, 9, 50)).inOrder()
    }

    @Test
    fun `DNT-02 daily totals count only time not counted yet, and store no session or metadata`() = runTest {
        policies.rows["chat"] =
            TrackingPolicyEntity("chat", PrivacyDao.DAILY_TOTALS, 0, countedUntilMs = at(today, 9, 15))
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        os.use("video", from = at(today, 10, 0), to = at(today, 10, 45))
        val ingestor = ingestor()

        ingestor.ingest()
        ingestor.ingest() // the same window again: nothing counted twice

        assertThat(sessionDao.minutesPerPackage()).containsExactly("video", 45L)
        assertThat(appDao.rows.keys).containsExactly("video")
        assertThat(policies.totals).containsExactly("chat" to today.toEpochDay(), 15L * 60_000)
        assertThat(policies.rows.getValue("chat").countedUntilMs).isEqualTo(at(today, 9, 30))
    }

    @Test
    fun `DNT-02 an excluded app stores nothing, an app tracked again starts at the cutoff`() = runTest {
        policies.rows["chat"] = TrackingPolicyEntity("chat", PrivacyDao.EXCLUDE, 0, 0)
        policies.rows["video"] = TrackingPolicyEntity("video", PrivacyDao.TRACKED, at(today, 10, 15), at(today, 10, 15))
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        os.use("video", from = at(today, 10, 0), to = at(today, 10, 45))

        ingestor().ingest()

        assertThat(sessionDao.minutesPerPackage()).containsExactly("video", 30L)
        assertThat(appDao.rows.keys).containsExactly("video")
        assertThat(policies.totals).isEmpty()
    }

    @Test
    fun `running twice with the same OS log changes nothing (no duplicates)`() = runTest {
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        val ingestor = ingestor()

        ingestor.ingest()
        val afterFirst = sessionDao.rows.map { it.copy(id = 0) }
        ingestor.ingest()

        assertThat(sessionDao.rows.map { it.copy(id = 0) }).containsExactlyElementsIn(afterFirst)
        assertThat(sessionDao.rows).hasSize(1)
    }

    @Test
    fun `a session still open at the first run is replaced, not duplicated, once it ends`() = runTest {
        os.resume("chat", at(today, 11, 50))
        clock.now = at(today, 12, 0)
        val ingestor = ingestor()

        ingestor.ingest()
        assertThat(sessionDao.minutesPerPackage()).containsExactly("chat", 10L) // open: closed at "now"

        os.pause("chat", at(today, 12, 20))
        clock.now = at(today, 13, 0)
        ingestor.ingest()

        assertThat(sessionDao.rows).hasSize(1)
        assertThat(sessionDao.minutesPerPackage()).containsExactly("chat", 30L)
    }

    @Test
    fun `an empty OS log never deletes stored days and keeps the checkpoint`() = runTest {
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        val ingestor = ingestor()
        ingestor.ingest()
        val checkpointBefore = checkpoint.lastIngestedAtNow()

        os.events.clear() // OS hiccup / log purged
        clock.now = at(today, 18, 0)
        val result = ingestor.ingest()

        assertThat(result).isEqualTo(IngestResult.NothingNew)
        assertThat(sessionDao.minutesPerPackage()).containsExactly("chat", 30L)
        assertThat(checkpoint.lastIngestedAtNow()).isEqualTo(checkpointBefore)
    }

    @Test
    fun `without usage access nothing is read or written`() = runTest {
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        os.hasAccess = false

        val result = ingestor().ingest()

        assertThat(result).isEqualTo(IngestResult.NoUsageAccess)
        assertThat(sessionDao.rows).isEmpty()
        assertThat(appDao.rows).isEmpty()
        assertThat(checkpoint.lastIngestedAtNow()).isNull()
    }

    @Test
    fun `days before the recompute window are left untouched`() = runTest {
        // History from 5 days ago that the OS no longer has.
        val old = today.minusDays(5)
        sessionDao.rows += UsageSessionEntity(1, "reader", at(old, 20, 0), at(old, 21, 0), old.toEpochDay())
        checkpoint.setLastIngestedAt(at(today.minusDays(1), 22, 0)) // last run yesterday -> recompute from yesterday
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))

        ingestor().ingest()

        assertThat(sessionDao.rows.map { it.packageName to it.dayEpoch })
            .containsExactly("reader" to old.toEpochDay(), "chat" to today.toEpochDay())
    }

    // ---- TRK-13: access revoked while a run is reading ----

    @Test
    fun `access revoked during the query is reported as no access, not as an empty log`() = runTest {
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        val ingestor = ingestor()
        ingestor.ingest()
        val checkpointBefore = checkpoint.lastIngestedAtNow()

        os.revokeDuringQuery = true
        val result = ingestor.ingest()

        assertThat(result).isEqualTo(IngestResult.NoUsageAccess)
        assertThat(sessionDao.minutesPerPackage()).containsExactly("chat", 30L)
        assertThat(checkpoint.lastIngestedAtNow()).isEqualTo(checkpointBefore)
    }

    @Test
    fun `a SecurityException from the OS means no access and writes nothing`() = runTest {
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        os.revokeDuringQuery = true
        os.throwOnRevoke = true

        val result = ingestor().ingest()

        assertThat(result).isEqualTo(IngestResult.NoUsageAccess)
        assertThat(sessionDao.rows).isEmpty()
        assertThat(checkpoint.lastIngestedAtNow()).isNull()
    }

    @Test
    fun `the repository turns a failed run into a Failed result and stays usable`() = runTest {
        val repository = OfflineFirstUsageRepository(
            sessionDao,
            ingestor(),
            checkpoint,
            os,
            clock,
            unlocks,
            object : DeviceDao {
                override suspend fun all() = emptyList<DeviceEntity>()
                override fun observeOtherPhones() = flowOf(emptyList<DeviceEntity>())
            },
        )
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        sessionDao.failNextWrite = true

        val failed = repository.refresh()
        val retried = repository.refresh()

        assertThat(failed).isInstanceOf(IngestResult.Failed::class.java)
        assertThat(retried).isEqualTo(IngestResult.Success(1))
        assertThat(sessionDao.minutesPerPackage()).containsExactly("chat", 30L)
    }

    // ---- TRK-14: restored history and incomplete event windows ----

    @Test
    fun `restored history survives a short OS log and two refreshes`() = runTest {
        // Old phone's rows for the three previous days, restored without a checkpoint (it isn't backed up).
        (1L..3L).map { today.minusDays(it) }.forEach { sessionDao.add("reader", at(it, 20, 0), at(it, 21, 0), it) }
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30)) // new phone: one day of log
        val ingestor = ingestor()

        ingestor.ingest()
        os.use("chat", from = at(today, 12, 30), to = at(today, 12, 45))
        clock.now = at(today, 13, 0)
        ingestor.ingest()
        ingestor.ingest()

        assertThat(sessionDao.rows.filter { it.packageName == "reader" }.map { it.dayEpoch })
            .containsExactlyElementsIn((1L..3L).map { today.minusDays(it).toEpochDay() })
        assertThat(sessionDao.minutesPerPackage()).containsExactly("reader", 180L, "chat", 45L)
    }

    @Test
    fun `restored rows win over the new phone's log for the time they cover, also on later refreshes`() = runTest {
        sessionDao.add("reader", at(today, 7, 0), at(today, 8, 0), today) // old phone, this morning
        os.use("chat", from = at(today, 6, 0), to = at(today, 6, 30)) // new phone, overlaps restored time
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        val ingestor = ingestor()

        ingestor.ingest()
        val afterFirst = sessionDao.minutesPerPackage()
        clock.now = at(today, 14, 0)
        ingestor.ingest()

        assertThat(afterFirst).containsExactly("reader", 60L, "chat", 30L)
        assertThat(sessionDao.minutesPerPackage()).isEqualTo(afterFirst)
        assertThat(checkpoint.protectedUntilNow()).isEqualTo(at(today, 8, 0))
    }

    @Test
    fun `a short log starting with a pause doesn't invent a session back to the backfill start`() = runTest {
        os.pause("video", at(today, 8, 0)) // was in front before the oldest event the OS kept
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))

        ingestor().ingest()

        assertThat(sessionDao.minutesPerPackage()).containsExactly("chat", 30L)
    }

    @Test
    fun `after a long gap the purged part of the last-run day is kept, not rebuilt`() = runTest {
        val lastDay = today.minusDays(UsageIngestor.SAFE_RECOMPUTE_DAYS + 2)
        sessionDao.add("reader", at(lastDay, 19, 0), at(lastDay, 20, 0), lastDay)
        checkpoint.setLastIngestedAt(at(lastDay, 20, 0))
        // The OS log now starts the next morning, with an app that was already in front.
        os.pause("video", at(lastDay.plusDays(1), 10, 0))
        os.use("chat", from = at(lastDay.plusDays(1), 11, 0), to = at(lastDay.plusDays(1), 11, 20))

        ingestor().ingest()

        assertThat(sessionDao.minutesPerPackage()).containsExactly("reader", 60L, "chat", 20L)
        assertThat(checkpoint.protectedUntilNow()).isEqualTo(at(lastDay.plusDays(1), 10, 0))
    }

    @Test
    fun `losing the checkpoint after sessions were written never double counts`() = runTest {
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        os.resume("video", at(today, 11, 40)) // still open at the first run
        ingestor().ingest()

        checkpoint = newCheckpoint() // crash before the checkpoint write, or app state cleared
        os.pause("video", at(today, 12, 10))
        clock.now = at(today, 13, 0)
        ingestor().ingest()

        assertThat(sessionDao.minutesPerPackage()).containsExactly("chat", 30L, "video", 30L)
    }

    @Test
    fun `a run that finds nothing new rewrites no rows (ARCH-06)`() = runTest {
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        val ingestor = ingestor()
        ingestor.ingest()
        val idsBefore = sessionDao.rows.map { it.id }

        clock.now = at(today, 13, 0)
        val result = ingestor.ingest()

        assertThat(result).isEqualTo(IngestResult.Success(1))
        assertThat(sessionDao.rows.map { it.id }).isEqualTo(idsBefore)
    }

    @Test
    fun `a failed session write keeps stored rows and the checkpoint`() = runTest {
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        val ingestor = ingestor()
        ingestor.ingest()
        val checkpointBefore = checkpoint.lastIngestedAtNow()

        os.use("video", from = at(today, 12, 0), to = at(today, 12, 30))
        clock.now = at(today, 13, 0)
        sessionDao.failNextWrite = true
        val failure = runCatching { ingestor.ingest() }

        assertThat(failure.isFailure).isTrue()
        assertThat(sessionDao.minutesPerPackage()).containsExactly("chat", 30L)
        assertThat(checkpoint.lastIngestedAtNow()).isEqualTo(checkpointBefore)
        assertThat(appDao.rows.keys).contains("video") // metadata first is harmless

        ingestor.ingest() // retry
        assertThat(sessionDao.minutesPerPackage()).containsExactly("chat", 30L, "video", 30L)
    }

    @Test
    fun `launchers and packages without a launcher icon are hidden by default`() = runTest {
        os.launchers += "launcher"
        os.invisible += "permissioncontroller"
        os.use("launcher", from = at(today, 9, 0), to = at(today, 9, 5))
        os.use("permissioncontroller", from = at(today, 9, 10), to = at(today, 9, 11))
        os.use("chat", from = at(today, 9, 20), to = at(today, 9, 30))

        ingestor().ingest()

        assertThat(appDao.rows.mapValues { it.value.excludedByDefault })
            .containsExactly("launcher", true, "permissioncontroller", true, "chat", false)
        assertThat(appDao.rows.getValue("permissioncontroller").label).isEqualTo("permissioncontroller")
    }

    // ---- REV-01: uninstalled apps keep their metadata and history ----

    @Test
    fun `REV-01 an app uninstalled after the cache expires keeps its label, category and screen time`() = runTest {
        os.categories["chat"] = SystemAppCategory.SOCIAL
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        val ingestor = ingestor()
        ingestor.ingest()
        val before = appDao.rows.getValue("chat")

        os.uninstalled += "chat"
        clock.now = at(today, 19, 0) // past the 6 h PackageManager cache: the OS is asked again
        val result = ingestor.ingest()

        assertThat(result).isEqualTo(IngestResult.Success(1)) // the morning session is recomputed in this run
        val after = appDao.rows.getValue("chat")
        assertThat(after.isInstalled).isFalse()
        assertThat(after.label).isEqualTo("Chat")
        assertThat(after.systemCategory).isEqualTo(SystemAppCategory.SOCIAL.name)
        assertThat(after.excludedByDefault).isFalse() // still counted in totals
        assertThat(after).isEqualTo(before.copy(isInstalled = false))
        assertThat(sessionDao.minutesPerPackage()).containsExactly("chat", 30L)
    }

    @Test
    fun `REV-01 a reinstalled app gets fresh metadata again`() = runTest {
        os.use("chat", from = at(today, 9, 0), to = at(today, 9, 30))
        val ingestor = ingestor()
        ingestor.ingest()
        os.uninstalled += "chat"
        clock.now = at(today, 19, 0)
        ingestor.ingest()

        os.uninstalled -= "chat"
        os.categories["chat"] = SystemAppCategory.SOCIAL
        clock.now = at(today.plusDays(1), 2, 0)
        ingestor.ingest()

        val row = appDao.rows.getValue("chat")
        assertThat(row.isInstalled).isTrue()
        assertThat(row.systemCategory).isEqualTo(SystemAppCategory.SOCIAL.name)
    }

    @Test
    fun `REV-01 fallback values still apply to a package never seen before`() = runTest {
        os.uninstalled += "gone"
        os.use("gone", from = at(today, 9, 0), to = at(today, 9, 30))

        ingestor().ingest()

        val row = appDao.rows.getValue("gone")
        assertThat(row.label).isEqualTo("gone")
        assertThat(row.systemCategory).isEqualTo(SystemAppCategory.UNDEFINED.name)
        assertThat(row.isInstalled).isFalse()
        assertThat(row.excludedByDefault).isTrue()
    }

    // ---- REV-07: midnight snapshot, cancellation propagation, backward clock clamp ----

    @Test
    fun `REV-07 midnight race derives today from the single now snapshot so queryFrom never exceeds now`() = runTest {
        checkpoint.setLastIngestedAt(at(today.plusDays(1), 12, 0))
        val beforeMidnight = at(today, 23, 59) + 59_999
        var calls = 0
        val midnightCrossingClock = object : TimeSource {
            override fun nowMillis() = if (calls++ == 0) beforeMidnight else beforeMidnight + 10
            override fun zone() = zone
        }
        os.use("chat", from = at(today, 22, 0), to = at(today, 22, 30))

        val result = ingestor(midnightCrossingClock).ingest()

        assertThat(result).isEqualTo(IngestResult.Success(1))
        assertThat(os.lastQuery).isEqualTo(at(today, 0, 0) to beforeMidnight)
        assertThat(sessionDao.minutesPerPackage()).containsExactly("chat", 30L)
    }

    @Test
    fun `REV-07 afterIngest rethrows CancellationException without executing block`() = runTest {
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        os.beforeEvents = {
            entered.complete(Unit)
            gate.await()
        }
        var blockRan = false
        val job = launch { ingestor().afterIngest { blockRan = true } }
        entered.await()
        job.cancelAndJoin()

        assertThat(job.isCancelled).isTrue()
        assertThat(blockRan).isFalse()

        os.beforeEvents = { throw CancellationException("cancelled") }
        try {
            ingestor().afterIngest { blockRan = true }
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // expected
        }
        assertThat(blockRan).isFalse()
    }

    @Test
    fun `REV-07 afterIngest still executes block when pre-refresh fails with non-cancellation error`() = runTest {
        os.beforeEvents = { error("os read failure") }
        var blockRan = false

        val result = ingestor().afterIngest {
            blockRan = true
            42
        }

        assertThat(blockRan).isTrue()
        assertThat(result).isEqualTo(42)
    }

    @Test
    fun `REV-07 backward clock jump clamps future countedUntilMs so subsequent DAILY_TOTALS usage counts`() =
        runTest {
            policies.rows["chat"] =
                TrackingPolicyEntity("chat", PrivacyDao.DAILY_TOTALS, 0, countedUntilMs = at(today.plusDays(2), 12, 0))
            policies.totals["chat" to today.toEpochDay()] = 20L * 60_000
            os.use("chat", from = at(today, 8, 0), to = at(today, 8, 20))
            clock.now = at(today, 12, 0)
            val ingestor = ingestor()

            ingestor.ingest()

            assertThat(policies.rows.getValue("chat").countedUntilMs).isEqualTo(at(today, 12, 0))
            assertThat(policies.totals).containsExactly("chat" to today.toEpochDay(), 20L * 60_000)

            os.use("chat", from = at(today, 13, 0), to = at(today, 13, 30))
            clock.now = at(today, 14, 0)
            ingestor.ingest()

            assertThat(policies.totals).containsExactly("chat" to today.toEpochDay(), 50L * 60_000)
            assertThat(policies.rows.getValue("chat").countedUntilMs).isEqualTo(at(today, 13, 30))
        }

    // ---- TRK-11: quick lock/unlock and system-surface / uninstall regressions ----

    @Test
    fun `TRK-11 quick lock and unlock within merge gap stores two sessions and records unlock`() = runTest {
        os.resume("chat", at(today, 9, 0))
        os.events += RawUsageEvent(at(today, 9, 10), RawEventType.KEYGUARD_SHOWN)
        os.events += RawUsageEvent(at(today, 9, 10) + 500L, RawEventType.KEYGUARD_HIDDEN)
        os.resume("chat", at(today, 9, 10) + 1_000L)
        os.pause("chat", at(today, 9, 20))

        val result = ingestor().ingest()

        assertThat(result).isEqualTo(IngestResult.Success(2))
        assertThat(sessionDao.rows.map { it.endMillis - it.startMillis })
            .containsExactly(10L * 60_000L, 10L * 60_000L - 1_000L)
            .inOrder()
        assertThat(unlocks.stored).containsExactly(at(today, 9, 10) + 500L)
    }

    @Test
    fun `TRK-11 system-surface defaults and cached labels survive refresh and uninstall`() = runTest {
        os.launchers += "com.android.launcher"
        os.invisible += listOf("com.android.systemui", "com.android.permissioncontroller")
        os.categories["chat"] = SystemAppCategory.SOCIAL
        os.use("com.android.launcher", from = at(today, 8, 55), to = at(today, 9, 0))
        os.use("com.android.systemui", from = at(today, 9, 0), to = at(today, 9, 1))
        os.use("com.android.permissioncontroller", from = at(today, 9, 1), to = at(today, 9, 2))
        os.use("chat", from = at(today, 9, 2), to = at(today, 9, 32))
        val ingestor = ingestor()

        ingestor.ingest()

        assertThat(appDao.rows.mapValues { it.value.excludedByDefault })
            .containsExactly(
                "com.android.launcher",
                true,
                "com.android.systemui",
                true,
                "com.android.permissioncontroller",
                true,
                "chat",
                false,
            )
        assertThat(appDao.rows.getValue("com.android.systemui").label).isEqualTo("com.android.systemui")

        appDao.setUserExcluded("com.android.systemui", false)
        appDao.setCategory("chat", 42L)
        os.uninstalled += "chat"
        clock.now = at(today, 19, 0)
        ingestor.ingest()

        val systemUi = appDao.rows.getValue("com.android.systemui")
        assertThat(systemUi.userExcluded).isFalse()
        assertThat(systemUi.excludedByDefault).isTrue()

        val chat = appDao.rows.getValue("chat")
        assertThat(chat.isInstalled).isFalse()
        assertThat(chat.label).isEqualTo("Chat")
        assertThat(chat.systemCategory).isEqualTo(SystemAppCategory.SOCIAL.name)
        assertThat(chat.excludedByDefault).isFalse()
        assertThat(chat.categoryId).isEqualTo(42L)
        assertThat(sessionDao.minutesPerPackage()["chat"]).isEqualTo(30L)
    }

    // ---- helpers & fakes ----

    private fun at(date: LocalDate, hour: Int, minute: Int): Long =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

    private class FakePolicies : IngestionPolicies {
        val rows = LinkedHashMap<String, TrackingPolicyEntity>()
        val totals = HashMap<Pair<String, Long>, Long>()

        override suspend fun current() = rows.values.toList()

        override suspend fun addCounted(totals: List<RetainedDailyTotalEntity>, countedUntil: Map<String, Long>) {
            totals.forEach { this.totals.merge(it.packageName to it.dayEpoch, it.foregroundMs, Long::plus) }
            countedUntil.forEach { (pkg, until) -> rows[pkg] = rows.getValue(pkg).copy(countedUntilMs = until) }
        }
    }

    private class FakeTimeSource(private val zone: ZoneId, var now: Long) : TimeSource {
        override fun nowMillis() = now
        override fun zone() = zone
    }

    /** The OS: an event log + usage access + package visibility. */
    private class FakeOs :
        UsageEventsDataSource,
        UsageAccessChecker,
        InstalledAppsDataSource {
        val events = mutableListOf<RawUsageEvent>()
        var hasAccess = true
        val launchers = mutableSetOf<String>()
        val invisible = mutableSetOf<String>()
        val uninstalled = mutableSetOf<String>()
        val categories = mutableMapOf<String, SystemAppCategory>()

        fun resume(pkg: String, at: Long) {
            events += RawUsageEvent(at, ACTIVITY_RESUMED, pkg, "Main")
        }
        fun pause(pkg: String, at: Long) {
            events += RawUsageEvent(at, ACTIVITY_PAUSED, pkg, "Main")
        }
        fun use(pkg: String, from: Long, to: Long) {
            resume(pkg, from)
            pause(pkg, to)
        }

        /** The user revokes access while the query runs: the OS answers with an empty log, or throws. */
        var revokeDuringQuery = false
        var throwOnRevoke = false
        var lastQuery: Pair<Long, Long>? = null
        var beforeEvents: (suspend () -> Unit)? = null

        override suspend fun events(fromMillis: Long, toMillis: Long): List<RawUsageEvent> {
            lastQuery = fromMillis to toMillis
            beforeEvents?.invoke()
            if (revokeDuringQuery) {
                hasAccess = false
                if (throwOnRevoke) throw SecurityException("usage access revoked")
            }
            return if (!hasAccess) emptyList() else events.filter { it.timestampMillis in fromMillis until toMillis }
        }

        override fun hasUsageAccess() = hasAccess

        override suspend fun appInfo(packageName: String): InstalledAppInfo? =
            if (packageName in invisible || packageName in uninstalled) {
                null
            } else {
                InstalledAppInfo(
                    packageName,
                    packageName.replaceFirstChar(Char::uppercase),
                    categories[packageName] ?: SystemAppCategory.UNDEFINED,
                    false,
                )
            }

        override suspend fun excludedByDefault(): Set<String> = launchers
    }

    /** In-memory stand-in for Room. `replaceFrom` (the default method under test) calls these. */
    private class FakeUsageSessionDao : UsageSessionDao {
        val rows = mutableListOf<UsageSessionEntity>()
        private var nextId = 1L

        /** Simulates a failed (rolled back) transaction: throws before anything is changed. */
        var failNextWrite = false

        fun minutesPerPackage(): Map<String, Long> =
            rows.groupBy { it.packageName }.mapValues { (_, s) -> s.sumOf { it.endMillis - it.startMillis } / 60_000 }

        fun add(pkg: String, start: Long, end: Long, day: LocalDate) {
            rows += UsageSessionEntity(nextId++, pkg, start, end, day.toEpochDay())
        }

        override suspend fun sessionsStartingFrom(cutoffMillis: Long, minDayEpoch: Long): List<UsageSessionEntity> =
            rows.filter { it.dayEpoch >= minDayEpoch && it.startMillis >= cutoffMillis }

        override suspend fun countSpanning(cutoffMillis: Long, minDayEpoch: Long): Int =
            rows.count { it.dayEpoch >= minDayEpoch && it.startMillis < cutoffMillis && it.endMillis > cutoffMillis }

        override suspend fun deleteStartingFrom(cutoffMillis: Long, minDayEpoch: Long) {
            if (failNextWrite) {
                failNextWrite = false
                error("disk full")
            }
            rows.removeAll { it.dayEpoch >= minDayEpoch && it.startMillis >= cutoffMillis }
        }
        override suspend fun trimSpanning(cutoffMillis: Long, minDayEpoch: Long) {
            rows.replaceAll {
                val spans = it.dayEpoch >= minDayEpoch && it.startMillis < cutoffMillis && it.endMillis > cutoffMillis
                if (spans) it.copy(endMillis = cutoffMillis) else it
            }
        }
        override suspend fun insertAll(sessions: List<UsageSessionEntity>) = insertRaw(sessions)

        override suspend fun insertRaw(sessions: List<UsageSessionEntity>) {
            sessions.forEach { rows += it.copy(id = nextId++) }
        }

        // Opens (is_start) aren't read by ingestion.
        override suspend fun markStarts(fromDay: Long, toDay: Long) = Unit
        override suspend fun latestSessionEnd(): Long? = rows.maxOfOrNull { it.endMillis }

        override fun observeFirstDay(allDevices: Boolean, deviceId: String?): Flow<Long?> =
            flowOf(rows.minOfOrNull { it.dayEpoch })

        override suspend fun dayBounds() =
            DayBoundsRow(rows.minOfOrNull { it.dayEpoch }, rows.maxOfOrNull { it.dayEpoch })
        override suspend fun sessionsOfDays(fromDay: Long, toDay: Long) =
            rows.filter { it.dayEpoch in fromDay..toDay }.sortedBy { it.startMillis }
        override suspend fun earliestSessionStart(): Long? = rows.minOfOrNull { it.startMillis }

        // Range queries (RANGE-02) aren't used by ingestion.
        override fun observeAppUsageInRange(
            fromMs: Long,
            toMs: Long,
            fromDay: Long,
            toDay: Long,
            includeExcluded: Boolean,
            allDevices: Boolean,
            deviceId: String?,
        ): Flow<List<AppDayUsageRow>> = emptyFlow()
        override fun observeTotalInRange(
            fromMs: Long,
            toMs: Long,
            fromDay: Long,
            toDay: Long,
            packageName: String?,
            allDevices: Boolean,
            deviceId: String?,
        ): Flow<RangeTotalRow> = emptyFlow()
        override fun observeSessionsInRange(
            fromMs: Long,
            toMs: Long,
            fromDay: Long,
            toDay: Long,
            packageName: String?,
            allDevices: Boolean,
            deviceId: String?,
        ): Flow<List<UsageSessionEntity>> = emptyFlow()
    }

    /** Mirrors AppDao's SQL semantics: insert-or-ignore, metadata update never touches user columns. */
    private class FakeAppDao : AppDao {
        val rows = linkedMapOf<String, AppEntity>()

        override fun observeApp(packageName: String): Flow<AppEntity?> = flowOf(rows[packageName])
        override fun observeAll(): Flow<List<AppEntity>> = flowOf(rows.values.toList())
        override suspend fun knownPackages(): List<String> = rows.keys.toList()
        override suspend fun all(): List<AppEntity> = rows.values.toList()
        override suspend fun insertIgnore(apps: List<AppEntity>) {
            apps.forEach { rows.putIfAbsent(it.packageName, it) }
        }
        override suspend fun updateMetadata(
            packageName: String,
            label: String,
            systemCategory: String,
            isInstalled: Boolean,
            excludedByDefault: Boolean,
        ) {
            rows.computeIfPresent(packageName) { _, e ->
                e.copy(
                    label = label,
                    systemCategory = systemCategory,
                    isInstalled = isInstalled,
                    excludedByDefault = excludedByDefault,
                )
            }
        }
        override suspend fun markUninstalled(packageName: String) {
            rows.computeIfPresent(packageName) { _, e -> e.copy(isInstalled = false) }
        }
        override suspend fun setUserExcluded(packageName: String, excluded: Boolean?) {
            rows.computeIfPresent(packageName) { _, e -> e.copy(userExcluded = excluded) }
        }
        override suspend fun setCategory(packageName: String, categoryId: Long?) {
            rows.computeIfPresent(packageName) { _, e -> e.copy(categoryId = categoryId) }
        }
        override suspend fun setCategory(packageNames: List<String>, categoryId: Long?) {
            packageNames.forEach { setCategory(it, categoryId) }
        }
    }
}

/** TRK-06: unlock instants, de-duplicated like the table's primary key. */
private class FakeUnlockEventDao : UnlockEventDao {
    val stored = sortedSetOf<Long>()

    override suspend fun insert(events: List<UnlockEventEntity>) {
        events.forEach { stored += it.atMs }
    }

    override fun observeCount(fromMs: Long, toMs: Long): Flow<Int> = flowOf(stored.count { it in fromMs until toMs })
}
