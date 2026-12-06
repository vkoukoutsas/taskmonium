package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.random.Random

/**
 * D-6 / RANGE-14 / ARCH-03 option A: the Year view's queries against three years of synthetic history (300,000
 * sessions, 80 apps). Measured on the JVM because device tests are frozen (TRK-09); SQLite is the same engine, the
 * phone is slower by a small factor. It checks that every range query reads `usage_sessions` through an index (no
 * full scan), prints the timings (see the test report's stdout) and fails only on a gross regression.
 *
 * Result 2026-12-06 (warm, desktop JVM): each year query ~0.9–1.2 s, the Year view's 16 queries ~3.7 s. The cost is
 * the correlated "opens" sub-query: the same total without it takes ~28 ms. A `LAG()` window rewrite counts the same
 * opens in ~0.3–0.4 s; an extra (package_name, end_ms) index changed nothing. The year queries scan one year of rows,
 * so the cost depends on a year's volume (~100k sessions), not on how many years are kept.
 *
 * ARCH-03 C (schema 6) stores the flag (`is_start`), so the year queries should now cost about the control's time.
 * The test checks that the stored flag counts the same opens as the old sub-query. New timings: pending the next run.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class LargeHistoryMeasurementTest {
    private lateinit var db: TaskmoniumDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TaskmoniumDatabase::class.java).build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun yearViewQueriesStayIndexedAndFastAt300kSessions() = runBlocking {
        val inserted = seed()
        assertEquals(SESSIONS_PER_DAY * DAYS, inserted.toLong())
        val dao = db.usageSessionDao()
        val lastDay = FIRST_DAY + DAYS - 1
        val yearFrom = (lastDay - YEAR_DAYS + 1) * DAY_MS
        val yearTo = (lastDay + 1) * DAY_MS
        val timings = linkedMapOf<String, Long>()

        timings["year app list"] = timed {
            dao.observeAppUsageInRange(yearFrom, yearTo, day(yearFrom) - 1, day(yearTo) + 1, false).first()
        }
        timings["year total"] = timed {
            dao.observeTotalInRange(yearFrom, yearTo, day(yearFrom) - 1, day(yearTo) + 1, null).first()
        }
        val prevFrom = yearFrom - YEAR_DAYS * DAY_MS
        timings["previous year total"] = timed {
            dao.observeTotalInRange(prevFrom, yearFrom, day(prevFrom) - 1, day(yearFrom) + 1, null).first()
        }
        timings["12 month totals"] = timed {
            (0 until MONTHS).forEach { m ->
                val from = yearFrom + m * MONTH_DAYS * DAY_MS
                val to = from + MONTH_DAYS * DAY_MS
                dao.observeTotalInRange(from, to, day(from) - 1, day(to) + 1, null).first()
            }
        }
        timings["first day"] = timed { dao.observeFirstDay().first() }
        timings["app detail: one app's year sessions"] = timed {
            dao.observeSessionsInRange(yearFrom, yearTo, day(yearFrom) - 1, day(yearTo) + 1, "app.p0").first()
        }
        val dayFrom = lastDay * DAY_MS
        timings["today app list"] = timed {
            dao.observeAppUsageInRange(dayFrom, dayFrom + DAY_MS, lastDay - 1, lastDay + 1, false).first()
        }
        // Control: the year total without the correlated "opens" sub-query (ARCH-03 option C would remove it).
        timings["control: year total without opens"] = timed {
            db.openHelper.readableDatabase.query(
                "SELECT SUM(MIN(end_ms, $yearTo) - MAX(start_ms, $yearFrom)) FROM usage_sessions " +
                    "WHERE day_epoch BETWEEN ${day(yearFrom) - 1} AND ${day(yearTo) + 1} " +
                    "AND end_ms > $yearFrom AND start_ms < $yearTo",
            ).use { it.moveToFirst() }
        }
        // Before ARCH-03 C: opens from the correlated sub-query per row. The stored flag must count the same.
        var subQueryOpens = 0L
        timings["before: year opens by sub-query"] = timed {
            subQueryOpens = db.openHelper.readableDatabase.query(subQueryOpens(yearFrom, yearTo)).use {
                it.moveToFirst()
                it.getLong(0)
            }
        }
        val daoOpens = dao.observeTotalInRange(yearFrom, yearTo, day(yearFrom) - 1, day(yearTo) + 1, null).first()
        assertEquals(subQueryOpens, daoOpens.sessionCount.toLong())

        val yearView = timings.filterKeys { it in YEAR_VIEW }.values.sum()
        println("RANGE-14 measurement, $inserted sessions over $DAYS days (JVM, Robolectric SQLite):")
        timings.forEach { (name, ms) -> println("  %-38s %6d ms".format(name, ms)) }
        println("  %-38s %6d ms".format("Year view total (16 queries)", yearView))

        plans(yearFrom, yearTo).forEach { (query, plan) ->
            println("  plan $query: $plan")
            assertTrue("$query must read usage_sessions through an index: $plan", "USING" in plan)
            assertFalse("$query scans usage_sessions without an index: $plan", FULL_SCAN.containsMatchIn(plan))
        }
        timings.forEach { (name, ms) -> assertTrue("$name took $ms ms", ms < GROSS_REGRESSION_MS) }
    }

    /** The opens query as it was before ARCH-03 C, as the reference for the stored flag. */
    private fun subQueryOpens(from: Long, to: Long): String = """
        SELECT COUNT(*) FROM usage_sessions s
        WHERE s.day_epoch BETWEEN ${day(from) - 1} AND ${day(to) + 1} AND s.end_ms > $from AND s.start_ms < $to
          AND s.start_ms >= $from
          AND NOT EXISTS (SELECT 1 FROM usage_sessions p WHERE p.package_name = s.package_name
                          AND p.day_epoch BETWEEN s.day_epoch - 1 AND s.day_epoch AND p.end_ms = s.start_ms)
    """.trimIndent()

    /** `EXPLAIN QUERY PLAN` of the year total and app list, with the same WHERE clauses as the DAO. */
    private fun plans(from: Long, to: Long): Map<String, String> {
        val where = "s.day_epoch BETWEEN ${day(from) - 1} AND ${day(to) + 1} AND s.end_ms > $from AND s.start_ms < $to"
        val queries = mapOf(
            "app list" to "SELECT s.package_name, SUM(s.end_ms - s.start_ms) FROM usage_sessions s " +
                "LEFT JOIN apps a ON a.package_name = s.package_name WHERE $where GROUP BY s.package_name",
            "opens lookup" to "SELECT COUNT(*) FROM usage_sessions s WHERE $where AND NOT EXISTS (SELECT 1 FROM " +
                "usage_sessions p WHERE p.package_name = s.package_name AND p.day_epoch BETWEEN s.day_epoch - 1 " +
                "AND s.day_epoch AND p.end_ms = s.start_ms)",
            "one app" to "SELECT * FROM usage_sessions s WHERE $where AND s.package_name = 'app.p0'",
        )
        val sql = db.openHelper.readableDatabase
        return queries.mapValues { (_, q) ->
            sql.query("EXPLAIN QUERY PLAN $q").use { c ->
                buildList { while (c.moveToNext()) add(c.getString(c.columnCount - 1)) }.joinToString(" | ")
            }
        }
    }

    /** Three years of days with [SESSIONS_PER_DAY] sessions each; one in ten continues the previous piece. */
    private suspend fun seed(): Int {
        val random = Random(SEED)
        db.appDao().upsertMetadata((0 until APPS).map { app("app.p$it") })
        var count = 0
        val batch = ArrayList<UsageSessionEntity>(BATCH)
        for (d in FIRST_DAY until FIRST_DAY + DAYS) {
            var t = d * DAY_MS + MORNING_MS
            var previous = "app.p0"
            repeat(SESSIONS_PER_DAY) {
                val continues = random.nextInt(CONTINUE_ONE_IN) == 0
                val pkg = if (continues) previous else "app.p${popular(random)}"
                if (!continues) t += random.nextLong(MAX_GAP_MS)
                val end = t + MIN_SESSION_MS + random.nextLong(MAX_SESSION_MS)
                batch += UsageSessionEntity(packageName = pkg, startMillis = t, endMillis = end, dayEpoch = d)
                t = end
                previous = pkg
            }
            if (batch.size >= BATCH) {
                db.usageSessionDao().insertAll(batch)
                count += batch.size
                batch.clear()
            }
        }
        db.usageSessionDao().insertAll(batch)
        return count + batch.size
    }

    /** A few apps get most of the time, like on a real phone. */
    private fun popular(random: Random): Int = (random.nextDouble() * random.nextDouble() * APPS).toInt()

    /** The second of two runs: the first warms the JIT and SQLite's page cache, like a screen that is already open. */
    private inline fun timed(block: () -> Unit): Long {
        block()
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / NANOS_PER_MS
    }

    private fun day(ms: Long): Long = Math.floorDiv(ms, DAY_MS)

    private fun app(pkg: String) = AppEntity(
        packageName = pkg,
        label = pkg,
        systemCategory = "UNDEFINED",
        isInstalled = true,
        excludedByDefault = false,
        firstSeenMillis = 0,
    )

    private companion object {
        const val SEED = 42
        const val APPS = 80
        const val DAYS = 1_095L
        const val SESSIONS_PER_DAY = 274
        const val FIRST_DAY = 19_000L
        const val YEAR_DAYS = 365L
        const val MONTHS = 12
        const val MONTH_DAYS = 30L
        const val BATCH = 20_000
        const val CONTINUE_ONE_IN = 10
        const val DAY_MS = 86_400_000L
        const val MORNING_MS = 7 * 3_600_000L
        const val MIN_SESSION_MS = 5_000L
        const val MAX_SESSION_MS = 240_000L
        const val MAX_GAP_MS = 60_000L
        const val NANOS_PER_MS = 1_000_000L

        /** Far above the measured times: catches a lost index or a query that loops, not normal noise. */
        const val GROSS_REGRESSION_MS = 15_000L

        val FULL_SCAN = Regex("""SCAN [sp](\s|$)""")
        val YEAR_VIEW = setOf("year app list", "year total", "previous year total", "12 month totals", "first day")
    }
}
