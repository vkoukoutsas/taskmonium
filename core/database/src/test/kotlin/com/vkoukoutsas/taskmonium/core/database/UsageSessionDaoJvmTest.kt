package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * ARCH-12: the JVM (Robolectric) twin of the instrumented `UsageSessionDaoTest`, so the history-preserving
 * `replaceFrom` and the range clipping are verified while device tests are frozen (TRK-09). Keep the two in step.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class UsageSessionDaoJvmTest {
    private lateinit var db: TaskmoniumDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TaskmoniumDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun aggregatesPerAppAndSkipsExcludedInTotals() = runTest {
        db.appDao().upsertMetadata(
            listOf(
                app("com.example.a", excluded = false),
                app("com.launcher", excluded = true),
            ),
        )
        db.usageSessionDao().insertAll(
            listOf(
                UsageSessionEntity(packageName = "com.example.a", startMillis = 0, endMillis = 1_000, dayEpoch = 100),
                UsageSessionEntity(
                    packageName = "com.example.a",
                    startMillis = 2_000,
                    endMillis = 4_000,
                    dayEpoch = 100,
                ),
                UsageSessionEntity(
                    packageName = "com.launcher",
                    startMillis = 5_000,
                    endMillis = 9_000,
                    dayEpoch = 100,
                ),
            ),
        )

        val rows = db.usageSessionDao().observeAppUsageForDay(100).first()
        assertEquals(listOf("com.launcher", "com.example.a"), rows.map { it.packageName })
        assertEquals(3_000L, rows.first { it.packageName == "com.example.a" }.foregroundMs)
        assertEquals(2, rows.first { it.packageName == "com.example.a" }.sessionCount)

        val totals = db.usageSessionDao().observeDayTotals(100, 100).first()
        assertEquals(3_000L, totals.single().foregroundMs) // launcher excluded
    }

    @Test
    fun replaceFromIsIdempotent() = runTest {
        val sessions = listOf(UsageSessionEntity(packageName = "p", startMillis = 0, endMillis = 10, dayEpoch = 5))
        db.usageSessionDao().replaceFrom(cutoffMillis = 0, minDayEpoch = 3, sessions = sessions)
        db.usageSessionDao().replaceFrom(cutoffMillis = 0, minDayEpoch = 3, sessions = sessions)
        assertEquals(10L, db.usageSessionDao().observeAppDayTotals("p", 0, 10).first().single().foregroundMs)
    }

    /** TRK-14: time before the cutoff is never deleted; a session spanning it is trimmed. */
    @Test
    fun replaceFromKeepsEarlierTimeAndTrimsSpanningSession() = runTest {
        val dao = db.usageSessionDao()
        dao.insertAll(
            listOf(
                session("old", 1_000, 2_000, 5), // before the cutoff: kept
                session("span", 4_000, 8_000, 5), // spans the cutoff: trimmed to 4_000..5_000
                session("late", 6_000, 7_000, 5), // after the cutoff: replaced
            ),
        )

        dao.replaceFrom(cutoffMillis = 5_000, minDayEpoch = 3, sessions = listOf(session("new", 5_000, 9_000, 5)))

        val rows = dao.observeAppUsageForDay(5).first().associate { it.packageName to it.foregroundMs }
        assertEquals(mapOf("old" to 1_000L, "span" to 1_000L, "new" to 4_000L), rows)
        assertEquals(9_000L, dao.latestSessionEnd())
    }

    @Test
    fun metadataRefreshKeepsUserChoices() = runTest {
        db.appDao().upsertMetadata(listOf(app("p", excluded = false)))
        db.appDao().setUserExcluded("p", true)
        db.appDao().upsertMetadata(listOf(app("p", excluded = false).copy(label = "Renamed")))
        val entity = db.appDao().observeApp("p").first()!!
        assertEquals("Renamed", entity.label)
        assertEquals(true, entity.userExcluded)
    }

    // --- RANGE-02 -------------------------------------------------------------------------------------------------

    @Test
    fun rangeQueriesClipSessionsCrossingTheEdges() = runTest {
        // Rolling 24 h at 15:00 on day 101 = [day 100 15:00, day 101 15:00). Times in ms since day 100 00:00 (UTC).
        val day100 = 100 * DAY
        db.appDao().upsertMetadata(listOf(app("a", excluded = false)))
        db.usageSessionDao().insertAll(
            listOf(
                // 14:00-16:00 on day 100: only 15:00-16:00 is inside -> 1 h
                session("a", day100 + 14 * HOUR, day100 + 16 * HOUR, 100),
                // 20:00-21:00 fully inside -> 1 h
                session("a", day100 + 20 * HOUR, day100 + 21 * HOUR, 100),
                // 14:30-15:30 on day 101: only 14:30-15:00 inside -> 30 min
                session("a", day100 + DAY + 14 * HOUR + 30 * MIN, day100 + DAY + 15 * HOUR + 30 * MIN, 101),
                // 10:00-11:00 on day 100: outside
                session("a", day100 + 10 * HOUR, day100 + 11 * HOUR, 100),
            ),
        )
        val from = day100 + 15 * HOUR
        val to = day100 + DAY + 15 * HOUR
        val dao = db.usageSessionDao()

        val apps = dao.observeAppUsageInRange(from, to, 99, 102).first()
        assertEquals(2 * HOUR + 30 * MIN, apps.single().foregroundMs)
        assertEquals(2, apps.single().sessionCount) // RANGE-12: the 14:00 session started before the range
        assertEquals(to, apps.single().lastUsedMs)

        val total = dao.observeTotalInRange(from, to, 99, 102, packageName = null).first()
        assertEquals(2 * HOUR + 30 * MIN, total.foregroundMs)
        assertEquals(2, total.sessionCount)
        assertEquals(HOUR, total.longestMs)

        assertEquals(3, dao.observeSessionsInRange(from, to, 99, 102, packageName = null).first().size)
    }

    @Test
    fun rangeTotalsSkipExcludedAppsUnlessAskedForThatApp() = runTest {
        db.appDao().upsertMetadata(listOf(app("a", excluded = false), app("launcher", excluded = true)))
        db.usageSessionDao().insertAll(listOf(session("a", 0, 1_000, 0), session("launcher", 2_000, 6_000, 0)))
        val dao = db.usageSessionDao()
        assertEquals(1_000L, dao.observeTotalInRange(0, DAY, -1, 1, packageName = null).first().foregroundMs)
        assertEquals(4_000L, dao.observeTotalInRange(0, DAY, -1, 1, packageName = "launcher").first().foregroundMs)
        assertEquals(
            listOf("a"),
            dao.observeSessionsInRange(0, DAY, -1, 1, packageName = null).first().map { it.packageName },
        )
    }

    /** RANGE-12: a midnight continuation isn't an open; RANGE-11: an empty window matches nothing. */
    @Test
    fun opensCountGenuineStartsAndEmptyWindowsMatchNothing() = runTest {
        val dao = db.usageSessionDao()
        val midnight = 101 * DAY
        dao.insertAll(
            listOf(
                session("a", midnight - 10 * MIN, midnight, 100),
                session("a", midnight, midnight + 10 * MIN, 101), // continuation
                session("a", midnight + HOUR, midnight + HOUR + MIN, 101), // a new open
            ),
        )

        val both = dao.observeTotalInRange(100 * DAY, 102 * DAY, 99, 102, packageName = null).first()
        assertEquals(2, both.sessionCount)
        val day101 = dao.observeTotalInRange(midnight, 102 * DAY, 100, 102, packageName = null).first()
        assertEquals(11 * MIN, day101.foregroundMs)
        assertEquals(1, day101.sessionCount)
        assertEquals(1, dao.observeAppUsageForDay(101).first().single().sessionCount)

        val empty = dao.observeTotalInRange(
            midnight + 5 * MIN,
            midnight + 5 * MIN,
            100,
            102,
            packageName = null,
        ).first()
        assertEquals(0L, empty.foregroundMs)
        assertEquals(0, empty.sessionCount)
        assertEquals(0, dao.observeSessionsInRange(midnight + 5 * MIN, midnight + 5 * MIN, 100, 102, null).first().size)
    }

    @Test
    fun emptyRangeTotalIsZero() = runTest {
        val total = db.usageSessionDao().observeTotalInRange(0, DAY, -1, 1, packageName = null).first()
        assertEquals(0L, total.foregroundMs)
        assertEquals(0, total.sessionCount)
        assertEquals(0L, total.longestMs)
    }

    @Test
    fun monthTotalsGroupByLocalCalendarMonth() = runTest {
        val jan31 = java.time.LocalDate.of(2026, 1, 31).toEpochDay()
        val feb1 = jan31 + 1
        db.usageSessionDao().insertAll(
            listOf(
                session("a", jan31 * DAY, jan31 * DAY + 1_000, jan31),
                session("a", feb1 * DAY, feb1 * DAY + 3_000, feb1),
                session("b", feb1 * DAY + 5_000, feb1 * DAY + 6_000, feb1),
            ),
        )
        val all = db.usageSessionDao().observeMonthTotals(jan31 - 30, feb1 + 27, packageName = null).first()
        assertEquals(listOf(2026 to 1, 2026 to 2), all.map { it.year to it.month })
        assertEquals(listOf(1_000L, 4_000L), all.map { it.foregroundMs })
        val onlyB = db.usageSessionDao().observeMonthTotals(jan31 - 30, feb1 + 27, packageName = "b").first()
        assertEquals(listOf(1_000L), onlyB.map { it.foregroundMs })
    }

    private fun session(pkg: String, start: Long, end: Long, day: Long) =
        UsageSessionEntity(packageName = pkg, startMillis = start, endMillis = end, dayEpoch = day)

    private companion object {
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
        const val DAY = 24 * HOUR
    }

    private fun app(pkg: String, excluded: Boolean) = AppEntity(
        packageName = pkg,
        label = pkg,
        systemCategory = "UNDEFINED",
        isInstalled = true,
        excludedByDefault = excluded,
        firstSeenMillis = 0,
    )
}
