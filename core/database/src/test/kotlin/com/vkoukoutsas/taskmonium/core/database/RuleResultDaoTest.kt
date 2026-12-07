package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.RuleResultEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * GOAL-10 / GOAL-19 / REV-05 on Room: final results are kept; a recalculation replaces a day range, stale
 * windows too.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class RuleResultDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        TaskmoniumDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val dao = db.ruleResultDao()

    @After
    fun tearDown() = db.close()

    @Test
    fun `a final result is never rewritten by insertNew`() = runTest {
        dao.insertNew(listOf(row("a", 10, 16, status = "MET")))
        dao.insertNew(listOf(row("a", 10, 16, status = "NOT_MET")))

        assertThat(dao.all().single().status).isEqualTo("MET")
    }

    @Test
    fun `replacing a day range drops those goals' stale windows only`() = runTest {
        dao.insertNew(
            listOf(
                row("a", 3, 9), // ends before the range: kept
                row("a", 10, 16), // a week that no longer exists: dropped
                row("a", 17, 23), // replaced below by a window with another start: dropped
                row("a", 24, 30, unit = "DAY"), // ends after the range: kept
                row("b", 10, 16), // another goal (deleted or archived): kept
            ),
        )

        dao.replaceEnding(listOf("a"), 10, 23, listOf(row("a", 11, 17, status = "OVER")))

        val rows = dao.all().associate { Triple(it.ruleUid, it.unit, it.windowStartDay) to it.status }
        assertThat(rows).containsExactly(
            Triple("a", "PERIOD", 3L),
            "MET",
            Triple("a", "PERIOD", 11L),
            "OVER",
            Triple("a", "DAY", 24L),
            "MET",
            Triple("b", "PERIOD", 10L),
            "MET",
        )
    }

    @Test
    fun `replacing with no goals or no results changes nothing else`() = runTest {
        dao.insertNew(listOf(row("a", 10, 16)))

        dao.replaceEnding(emptyList(), 0, 100, emptyList())

        assertThat(dao.count()).isEqualTo(1)
    }

    @Test
    fun `REV-18 replaceEnding chunks deleteEnding past 1000 rule uids`() = runTest {
        val count = 1_205
        val uids = (0 until count).map { "rule-$it" }
        dao.insertNew(uids.map { row(it, 10, 16) } + row("keep-other", 10, 16))

        dao.replaceEnding(uids, 10, 16, uids.map { row(it, 10, 16, status = "OVER") })

        val byUid = dao.all().associateBy { it.ruleUid }
        assertThat(byUid).hasSize(count + 1)
        assertThat(byUid.getValue("keep-other").status).isEqualTo("MET")
        assertThat(uids.all { byUid.getValue(it).status == "OVER" }).isTrue()
    }

    private fun row(uid: String, start: Long, end: Long, status: String = "MET", unit: String = "PERIOD") =
        RuleResultEntity(
            ruleUid = uid,
            unit = unit,
            windowStartDay = start,
            windowEndDay = end,
            status = status,
            amount = 1,
            target = 1,
            metByPartUid = null,
            definition = "{}",
            source = "BACKFILL",
            computedAtMs = 0,
        )
}
