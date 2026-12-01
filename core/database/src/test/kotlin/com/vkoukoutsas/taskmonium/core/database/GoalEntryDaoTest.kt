package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.GoalEntryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** CUS-02 / CUS-03 on Room: totals per window, newest entry, a day's replacement and deleting a goal with its log. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class GoalEntryDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        TaskmoniumDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val dao = db.goalEntryDao()

    @After
    fun tearDown() = db.close()

    @Test
    fun `totals cover inclusive days per goal, with the last day`() = runTest {
        dao.insert(entry("a1", "water", day = 10, at = 1, amount = 2))
        dao.insert(entry("a2", "water", day = 11, at = 2, amount = 3))
        dao.insert(entry("a3", "water", day = 12, at = 3, amount = 5)) // outside
        dao.insert(entry("b1", "vitamin", day = 10, at = 4, amount = 1))
        dao.insert(entry("c1", "pages", day = 3, at = 5, amount = 9)) // a goal with nothing in the window
        dao.insert(entry("d1", "yoga", day = 11, at = 6, amount = 1)) // walked past "pages" (ARCH-15)

        val totals = dao.observeTotals(10, 11).first().associateBy { it.ruleUid }
        assertThat(totals.keys).containsExactly("water", "vitamin", "yoga")
        assertThat(totals.getValue("water").total).isEqualTo(5)
        assertThat(totals.getValue("water").lastDay).isEqualTo(11)
        assertThat(totals.getValue("vitamin").total).isEqualTo(1)
        assertThat(dao.observeTotals(20, 30).first()).isEmpty()

        assertThat(dao.latest("water", 10, 11)?.uid).isEqualTo("a2")
        assertThat(
            dao.observeEntries("water", 0, 99).first().map {
                it.uid
            },
        ).containsExactly("a3", "a2", "a1").inOrder()
    }

    @Test
    fun `setting a day's amount replaces that day only`() = runTest {
        dao.insert(entry("a1", "water", day = 10, at = 1, amount = 2))
        dao.insert(entry("a2", "water", day = 10, at = 2, amount = 3))
        dao.insert(entry("a3", "water", day = 11, at = 3, amount = 1))
        dao.replaceDay("water", 10, entry("n", "water", day = 10, at = 4, amount = 7))
        assertThat(dao.observeEntries("water", 10, 10).first().map { it.amount }).containsExactly(7)
        dao.replaceDay("water", 10, null)
        assertThat(dao.observeEntries("water", 0, 99).first().map { it.uid }).containsExactly("a3")
    }

    @Test
    fun `deleting a goal deletes its entries and nothing else`() = runTest {
        val rules = db.usageRuleDao()
        val id = rules.upsert(custom("water"))
        rules.upsert(custom("vitamin"))
        dao.insert(entry("a1", "water", day = 10, at = 1, amount = 2))
        dao.insert(entry("b1", "vitamin", day = 10, at = 2, amount = 1))

        rules.deleteWithEntries(id)
        assertThat(dao.count("water")).isEqualTo(0)
        assertThat(dao.count("vitamin")).isEqualTo(1)
        assertThat(rules.observeAll().first().map { it.uid }).containsExactly("vitamin")
    }

    @Test
    fun `archiving keeps the entries`() = runTest {
        val rules = db.usageRuleDao()
        val id = rules.upsert(custom("water"))
        dao.insert(entry("a1", "water", day = 10, at = 1, amount = 2))
        rules.setArchivedAt(id, 42)
        assertThat(rules.observeById(id).first()?.archivedAt).isEqualTo(42)
        assertThat(dao.count("water")).isEqualTo(1)
        rules.setArchivedAt(id, null)
        assertThat(rules.observeById(id).first()?.archivedAt).isNull()
    }

    private fun entry(uid: String, rule: String, day: Long, at: Long, amount: Int) =
        GoalEntryEntity(uid = uid, ruleUid = rule, day = day, loggedAtMs = at, amount = amount)

    private fun custom(uid: String) = UsageRuleEntity(
        uid = uid,
        targetType = "CUSTOM",
        targetLabel = uid,
        type = "MIN_GOAL",
        minutesPerDay = 1,
        metric = "CUSTOM_COUNT",
        customKind = "CHECK",
    )
}
