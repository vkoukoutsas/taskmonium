package com.vkoukoutsas.taskmonium.core.data.ingest

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.AppDayUsageRow
import com.vkoukoutsas.taskmonium.core.database.model.DayTotalRow
import com.vkoukoutsas.taskmonium.core.database.model.MonthTotalRow
import com.vkoukoutsas.taskmonium.core.database.model.RangeTotalRow
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.SystemAppCategory
import com.vkoukoutsas.taskmonium.core.usagestats.InstalledAppInfo
import com.vkoukoutsas.taskmonium.core.usagestats.InstalledAppsDataSource
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.ACTIVITY_PAUSED
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.ACTIVITY_RESUMED
import com.vkoukoutsas.taskmonium.core.usagestats.RawUsageEvent
import com.vkoukoutsas.taskmonium.core.usagestats.UsageAccessChecker
import com.vkoukoutsas.taskmonium.core.usagestats.UsageEventsDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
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
    private val clock = FakeTimeSource(zone, at(today, 12, 0))
    private val checkpoint = IngestionCheckpointDataSource(
        PreferenceDataStoreFactory.create(scope = dataStoreScope) { tmp.newFile("ingestion.preferences_pb") },
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun ingestor() = UsageIngestor(
        eventsDataSource = os,
        usageAccessChecker = os,
        installedApps = os,
        sessionDao = sessionDao,
        appDao = appDao,
        checkpoint = checkpoint,
        timeSource = clock,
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

    // ---- helpers & fakes ----

    private fun at(date: LocalDate, hour: Int, minute: Int): Long =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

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

        override suspend fun events(fromMillis: Long, toMillis: Long): List<RawUsageEvent> =
            if (!hasAccess) emptyList() else events.filter { it.timestampMillis in fromMillis until toMillis }

        override fun hasUsageAccess() = hasAccess

        override suspend fun appInfo(packageName: String): InstalledAppInfo? = if (packageName in invisible) {
            null
        } else {
            InstalledAppInfo(
                packageName,
                packageName.replaceFirstChar(Char::uppercase),
                SystemAppCategory.UNDEFINED,
                false,
            )
        }

        override suspend fun excludedByDefault(): Set<String> = launchers
    }

    /** In-memory stand-in for Room. `replaceFromDay` (the default method under test) calls these. */
    private class FakeUsageSessionDao : UsageSessionDao {
        val rows = mutableListOf<UsageSessionEntity>()
        private var nextId = 1L

        fun minutesPerPackage(): Map<String, Long> =
            rows.groupBy { it.packageName }.mapValues { (_, s) -> s.sumOf { it.endMillis - it.startMillis } / 60_000 }

        override suspend fun deleteFromDay(fromDayEpoch: Long) {
            rows.removeAll { it.dayEpoch >= fromDayEpoch }
        }
        override suspend fun insertAll(sessions: List<UsageSessionEntity>) {
            sessions.forEach { rows += it.copy(id = nextId++) }
        }

        override fun observeAppUsageForDay(dayEpoch: Long): Flow<List<AppDayUsageRow>> = emptyFlow()
        override fun observeDayTotals(fromDayEpoch: Long, toDayEpoch: Long): Flow<List<DayTotalRow>> = emptyFlow()
        override fun observeAppDayTotals(
            packageName: String,
            fromDayEpoch: Long,
            toDayEpoch: Long,
        ): Flow<List<DayTotalRow>> = emptyFlow()
        override fun observeSessions(packageName: String, dayEpoch: Long): Flow<List<UsageSessionEntity>> = emptyFlow()
        override fun observeFirstDay(): Flow<Long?> = flowOf(rows.minOfOrNull { it.dayEpoch })

        // Range queries (RANGE-02) aren't used by ingestion.
        override fun observeAppUsageInRange(
            fromMs: Long,
            toMs: Long,
            fromDay: Long,
            toDay: Long,
        ): Flow<List<AppDayUsageRow>> = emptyFlow()
        override fun observeTotalInRange(
            fromMs: Long,
            toMs: Long,
            fromDay: Long,
            toDay: Long,
            packageName: String?,
        ): Flow<RangeTotalRow> = emptyFlow()
        override fun observeSessionsInRange(
            fromMs: Long,
            toMs: Long,
            fromDay: Long,
            toDay: Long,
            packageName: String?,
        ): Flow<List<UsageSessionEntity>> = emptyFlow()
        override fun observeMonthTotals(fromDay: Long, toDay: Long, packageName: String?): Flow<List<MonthTotalRow>> =
            emptyFlow()
    }

    /** Mirrors AppDao's SQL semantics: insert-or-ignore, metadata update never touches user columns. */
    private class FakeAppDao : AppDao {
        val rows = linkedMapOf<String, AppEntity>()

        override fun observeApp(packageName: String): Flow<AppEntity?> = flowOf(rows[packageName])
        override fun observeAll(): Flow<List<AppEntity>> = flowOf(rows.values.toList())
        override suspend fun knownPackages(): List<String> = rows.keys.toList()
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
    }
}
