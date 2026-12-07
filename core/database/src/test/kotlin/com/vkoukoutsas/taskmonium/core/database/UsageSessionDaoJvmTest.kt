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

        val rows = db.usageSessionDao().observeAppUsageInRange(0, 10_000, 99, 101, includeExcluded = true).first()
        assertEquals(listOf("com.launcher", "com.example.a"), rows.map { it.packageName })
        assertEquals(listOf(true, false), rows.map { it.isExcluded }) // listed, flagged for Settings
        assertEquals(3_000L, rows.first { it.packageName == "com.example.a" }.foregroundMs)
        assertEquals(2, rows.first { it.packageName == "com.example.a" }.sessionCount)

        val total = db.usageSessionDao().observeTotalInRange(0, 10_000, 99, 101, packageName = null).first()
        assertEquals(3_000L, total.foregroundMs) // launcher excluded

        // ARCH-15: the per-app list filters excluded apps in SQL unless asked for them.
        val visible = db.usageSessionDao().observeAppUsageInRange(0, 10_000, 99, 101, includeExcluded = false).first()
        assertEquals(listOf("com.example.a"), visible.map { it.packageName })
    }

    /** ARCH-15: the latest end is found within the newest days, even when a later session carries an earlier day. */
    // DATA-10: range reads pick this phone, one imported phone or all of them.
    @Test
    fun rangeReadsFollowTheDeviceFilter() = runTest {
        val dao = db.usageSessionDao()
        dao.insertAll(
            listOf(
                session("mine", 1_000, 2_000, 1),
                session("theirs", 1_500, 3_500, 1).copy(deviceId = "tablet"),
                session("far", 1_000, 1_100, 1).copy(deviceId = "laptop"),
            ),
        )
        suspend fun total(all: Boolean, id: String?) =
            dao.observeTotalInRange(0, 10_000, 0, 2, null, all, id).first().foregroundMs
        assertEquals(1_000L, total(all = false, id = null))
        assertEquals(2_000L, total(all = false, id = "tablet"))
        assertEquals(3_100L, total(all = true, id = null))
        val apps = dao.observeAppUsageInRange(0, 10_000, 0, 2, false, allDevices = true).first()
        assertEquals(setOf("mine", "theirs", "far"), apps.map { it.packageName }.toSet())
        assertEquals(
            listOf("theirs"),
            dao.observeSessionsInRange(0, 10_000, 0, 2, null, deviceId = "tablet").first().map { it.packageName },
        )
        assertEquals(1L, dao.observeFirstDay(deviceId = "laptop").first())
        assertEquals(null, dao.observeFirstDay(deviceId = "none").first())
    }

    @Test
    fun latestSessionEndToleratesAZoneChangeBackwards() = runTest {
        val dao = db.usageSessionDao()
        assertEquals(null, dao.latestSessionEnd())
        dao.insertAll(
            listOf(
                session("old", 1_000, 2_000, 1),
                session("east", 3_000, 4_000, 11), // recorded at UTC+14
                session("west", 5_000, 6_000, 10), // later, recorded at UTC-12: one day earlier
            ),
        )
        assertEquals(6_000L, dao.latestSessionEnd())
    }

    @Test
    fun replaceFromIsIdempotent() = runTest {
        val sessions = listOf(UsageSessionEntity(packageName = "p", startMillis = 0, endMillis = 10, dayEpoch = 5))
        db.usageSessionDao().replaceFrom(cutoffMillis = 0, minDayEpoch = 3, sessions = sessions)
        db.usageSessionDao().replaceFrom(cutoffMillis = 0, minDayEpoch = 3, sessions = sessions)
        assertEquals(10L, db.usageSessionDao().observeTotalInRange(0, DAY, 4, 6, "p").first().foregroundMs)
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

        val rows = dao.observeAppUsageInRange(0, DAY, 4, 6, includeExcluded = true).first()
            .associate { it.packageName to it.foregroundMs }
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

    /** REV-01: an uninstall (fallback entry) only clears is_installed; history keeps its name and its totals. */
    @Test
    fun uninstallKeepsCachedMetadataAndTotals() = runTest {
        val dao = db.appDao()
        dao.upsertMetadata(listOf(app("chat", excluded = false).copy(label = "Chat", systemCategory = "SOCIAL")))
        db.usageSessionDao().insertAll(listOf(session("chat", 0, 3_000, 0)))

        val fallback = AppEntity(
            packageName = "chat",
            label = "chat",
            systemCategory = "UNDEFINED",
            isInstalled = false,
            excludedByDefault = true,
            firstSeenMillis = 99,
        )
        dao.upsertMetadata(listOf(fallback, fallback.copy(packageName = "unseen")))

        val chat = dao.observeApp("chat").first()!!
        assertEquals(false, chat.isInstalled)
        assertEquals("Chat", chat.label)
        assertEquals("SOCIAL", chat.systemCategory)
        assertEquals(false, chat.excludedByDefault)
        assertEquals(0L, chat.firstSeenMillis)
        assertEquals(fallback.copy(packageName = "unseen"), dao.observeApp("unseen").first())
        val total = db.usageSessionDao().observeTotalInRange(0, DAY, -1, 1, packageName = null).first()
        assertEquals(3_000L, total.foregroundMs)
        assertEquals(
            listOf("chat"),
            db.usageSessionDao().observeAppUsageInRange(0, DAY, -1, 1, includeExcluded = false).first()
                .map { it.packageName },
        )

        // Reinstalled: fresh metadata applies again.
        dao.upsertMetadata(listOf(app("chat", excluded = false).copy(label = "Chat 2")))
        assertEquals(true, dao.observeApp("chat").first()!!.isInstalled)
        assertEquals("Chat 2", dao.observeApp("chat").first()!!.label)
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

        val apps = dao.observeAppUsageInRange(from, to, 99, 102, includeExcluded = true).first()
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
        val opens = dao.observeAppUsageInRange(midnight, 102 * DAY, 100, 102, includeExcluded = true).first()
        assertEquals(1, opens.single().sessionCount)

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

    /** ARCH-03 C: a piece continued by a later refresh (ingestion cutoff) is still one open; a trimmed span too. */
    @Test
    fun storedStartFlagFollowsLaterRefreshes() = runTest {
        val dao = db.usageSessionDao()
        val day = 100 * DAY
        dao.insertAll(listOf(session("a", day + HOUR, day + HOUR + 5 * MIN, 100)))
        // The next refresh recomputes from the cutoff (the end of the stored piece) and continues it.
        dao.replaceFrom(
            cutoffMillis = day + HOUR + 5 * MIN,
            minDayEpoch = 99,
            sessions = listOf(
                session("a", day + HOUR + 5 * MIN, day + HOUR + 9 * MIN, 100), // continuation
                session("a", day + 2 * HOUR, day + 2 * HOUR + MIN, 100), // a new open
            ),
        )
        assertEquals(2, dao.observeTotalInRange(day, day + DAY, 99, 101, packageName = null).first().sessionCount)

        // A later piece on the next day that starts at midnight, inserted before its predecessor exists.
        dao.insertAll(listOf(session("b", day + DAY, day + DAY + MIN, 101)))
        assertEquals(1, dao.observeTotalInRange(day + DAY, day + 2 * DAY, 100, 102, "b").first().sessionCount)
        dao.insertAll(listOf(session("b", day + DAY - MIN, day + DAY, 100)))
        assertEquals(1, dao.observeTotalInRange(day, day + 2 * DAY, 99, 102, "b").first().sessionCount)
    }

    @Test
    fun emptyRangeTotalIsZero() = runTest {
        val total = db.usageSessionDao().observeTotalInRange(0, DAY, -1, 1, packageName = null).first()
        assertEquals(0L, total.foregroundMs)
        assertEquals(0, total.sessionCount)
        assertEquals(0L, total.longestMs)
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
