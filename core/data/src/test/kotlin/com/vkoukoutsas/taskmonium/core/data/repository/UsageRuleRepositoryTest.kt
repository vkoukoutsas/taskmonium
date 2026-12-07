package com.vkoukoutsas.taskmonium.core.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.dao.UsageRuleDao
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.datastore.UserPreferencesDataSource
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.DayOfWeek
import java.time.LocalDate

/** GOAL-02 / GOAL-11: validation on save, uid assignment and the typed-target mapping. */
class UsageRuleRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dao = FakeUsageRuleDao()
    private val prefs by lazy {
        val scope = CoroutineScope(SupervisorJob())
        UserPreferencesDataSource(PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("p.preferences_pb") })
    }
    private val repository by lazy { DefaultUsageRuleRepository(dao, prefs) }

    @Test
    fun `the user's order is kept as uids, empty until set`() = runTest {
        assertThat(repository.observeRuleOrder().first()).isEmpty()
        repository.setRuleOrder(listOf("b", "a", "c"))
        assertThat(repository.observeRuleOrder().first()).containsExactly("b", "a", "c").inOrder()
    }

    @Test
    fun `a new rule gets a uid and typed target columns`() = runTest {
        val id = repository.saveRule(rule(RuleTarget.CategoryTarget(3), RuleType.MIN_GOAL, 120))
        val stored = dao.rows.getValue(id)
        assertThat(stored.uid).hasLength(36)
        assertThat(stored.targetType).isEqualTo("CATEGORY")
        assertThat(stored.targetCategoryId).isEqualTo(3)
        assertThat(stored.targetPackage).isNull()

        val appId = repository.saveRule(rule(RuleTarget.App("com.duolingo"), RuleType.MIN_GOAL, 5))
        assertThat(dao.rows.getValue(appId).targetPackage).isEqualTo("com.duolingo")
        assertThat(repository.observeRules().first().map { it.target })
            .containsExactly(RuleTarget.CategoryTarget(3), RuleTarget.App("com.duolingo")).inOrder()
    }

    @Test
    fun `editing keeps the id and uid`() = runTest {
        val id = repository.saveRule(rule(RuleTarget.TotalScreenTime, RuleType.LIMIT, 180))
        val saved = repository.observeRule(id).first()!!
        assertThat(repository.saveRule(saved.copy(amount = 150))).isEqualTo(id)
        assertThat(repository.observeRule(id).first()).isEqualTo(saved.copy(amount = 150))
    }

    @Test
    fun `invalid rules are rejected`() = runTest {
        listOf(
            rule(RuleTarget.TotalScreenTime, RuleType.LIMIT, 0),
            rule(RuleTarget.TotalScreenTime, RuleType.LIMIT, 1441),
            rule(RuleTarget.TotalScreenTime, RuleType.LIMIT, 60).copy(activeDays = emptySet()),
            rule(RuleTarget.NoTarget, RuleType.LIMIT, 60), // enabled without a target
        ).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                kotlinx.coroutines.runBlocking { repository.saveRule(invalid) }
            }
        }
        assertThat(dao.rows).isEmpty()
        // Boundaries are valid; a disabled draft may lack a target.
        repository.saveRule(rule(RuleTarget.TotalScreenTime, RuleType.LIMIT, 1))
        repository.saveRule(rule(RuleTarget.TotalScreenTime, RuleType.LIMIT, 1440))
        repository.saveRule(rule(RuleTarget.NoTarget, RuleType.LIMIT, 60).copy(enabled = false))
        assertThat(dao.rows).hasSize(3)
    }

    @Test
    fun `a category draft without a category reads as a disabled rule without target`() = runTest {
        dao.rows[9] = UsageRuleEntity(
            id = 9,
            uid = "u",
            targetType = "CATEGORY",
            targetLabel = "German learning",
            type = "MIN_GOAL",
            minutesPerDay = 120,
            enabled = true, // even if a row says enabled, a rule without target is never active
        )
        dao.changes.value++
        val draft = repository.observeRule(9).first()!!
        assertThat(draft.target).isEqualTo(RuleTarget.NoTarget)
        assertThat(draft.enabled).isFalse()
        assertThat(draft.targetLabel).isEqualTo("German learning")
    }

    @Test
    fun `fitness rules round-trip with metric and activity group`() = runTest {
        val steps = rule(RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 8000)
        val rides = rule(RuleTarget.Fitness(RuleMetric.ACTIVITY_SESSIONS, ActivityGroup.CYCLING), RuleType.MIN_GOAL, 3)
            .copy(period = RulePeriod.Weekly)
        val anyMinutes = rule(RuleTarget.Fitness(RuleMetric.ACTIVITY_MINUTES), RuleType.MIN_GOAL, 150)
            .copy(period = RulePeriod.Weekly)
        val ids = listOf(steps, rides, anyMinutes).map { repository.saveRule(it) }

        val stored = ids.map { dao.rows.getValue(it) }
        assertThat(stored.map { it.targetType }).containsExactly("FITNESS", "FITNESS", "FITNESS")
        assertThat(stored.map { it.metric }).containsExactly("STEPS", "ACTIVITY_SESSIONS", "ACTIVITY_MINUTES").inOrder()
        assertThat(stored.map { it.targetActivity }).containsExactly(null, "CYCLING", null).inOrder()
        assertThat(stored.map { it.minutesPerDay }).containsExactly(8000, 3, 150).inOrder()
        assertThat(repository.observeRules().first().map { it.target }).containsExactly(
            RuleTarget.Fitness(RuleMetric.STEPS),
            RuleTarget.Fitness(RuleMetric.ACTIVITY_SESSIONS, ActivityGroup.CYCLING),
            RuleTarget.Fitness(RuleMetric.ACTIVITY_MINUTES),
        ).inOrder()
        // Screen-time rules keep their metric.
        val app = repository.saveRule(rule(RuleTarget.App("com.duolingo"), RuleType.MIN_GOAL, 5))
        assertThat(dao.rows.getValue(app).metric).isEqualTo("SCREEN_TIME")
    }

    @Test
    fun `fitness rules are goals only and within their metric's range`() = runTest {
        listOf(
            rule(RuleTarget.Fitness(RuleMetric.STEPS), RuleType.LIMIT, 8000), // no limits on steps
            rule(RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 50), // below 100 steps
            rule(RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 100_001),
            rule(RuleTarget.Fitness(RuleMetric.ACTIVITY_SESSIONS), RuleType.MIN_GOAL, 11),
        ).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                kotlinx.coroutines.runBlocking { repository.saveRule(invalid) }
            }
        }
        repository.saveRule(
            rule(RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 70_000).copy(period = RulePeriod.Weekly),
        )
        assertThat(dao.rows).hasSize(1)
    }

    @Test
    fun `a fitness row with an unknown metric is skipped`() = runTest {
        dao.rows[3] = UsageRuleEntity(
            id = 3,
            uid = "f",
            targetType = "FITNESS",
            type = "MIN_GOAL",
            minutesPerDay = 10,
            metric = "SLEEP_HOURS",
        )
        dao.changes.value++
        assertThat(repository.observeRules().first()).isEmpty()
    }

    @Test
    fun `custom goals round-trip with kind, unit, step, icon, once period and reminder`() = runTest {
        val water = rule(RuleTarget.Custom(CustomKind.AMOUNT, "glasses", 2, "💧"), RuleType.MIN_GOAL, 8)
            .copy(targetLabel = "Water", reminderMinute = 9 * 60)
        val rent = rule(RuleTarget.Custom(), RuleType.MIN_GOAL, 1)
            .copy(targetLabel = "Pay the rent", period = RulePeriod.Once(DAY, DAY.plusDays(4)))
        val books = rule(RuleTarget.Custom(CustomKind.AMOUNT, "books"), RuleType.MIN_GOAL, 100)
            .copy(targetLabel = "Books", period = RulePeriod.Once(DAY))
        val ids = listOf(water, rent, books).map { repository.saveRule(it) }

        val stored = dao.rows.getValue(ids[0])
        assertThat(stored.targetType).isEqualTo("CUSTOM")
        assertThat(stored.metric).isEqualTo("CUSTOM_COUNT")
        assertThat(stored.customKind).isEqualTo("AMOUNT")
        assertThat(stored.customStep).isEqualTo(2)
        assertThat(dao.rows.getValue(ids[1]).periodType).isEqualTo("ONCE")
        assertThat(dao.rows.getValue(ids[2]).periodEnd).isNull()

        val read = repository.observeRules().first()
        assertThat(read.map { it.copy(id = 0, uid = "") })
            .containsExactly(water, rent, books)
            .inOrder()
    }

    @Test
    fun `custom goals need a name, no hard limit, and a valid unit`() = runTest {
        listOf(
            rule(RuleTarget.Custom(), RuleType.MIN_GOAL, 1), // no name
            rule(RuleTarget.Custom(), RuleType.MIN_GOAL, 1).copy(targetLabel = "x".repeat(61)),
            rule(RuleTarget.Custom(), RuleType.LIMIT, 3).copy(targetLabel = "Coffee"),
            rule(RuleTarget.Custom(CustomKind.AMOUNT, step = 0), RuleType.MIN_GOAL, 3).copy(targetLabel = "Water"),
            rule(RuleTarget.Custom(), RuleType.MIN_GOAL, 1)
                .copy(targetLabel = "Rent", period = RulePeriod.Once(DAY, DAY.minusDays(1))),
            rule(RuleTarget.TotalScreenTime, RuleType.LIMIT, 60).copy(period = RulePeriod.Once(DAY)),
        ).forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                kotlinx.coroutines.runBlocking { repository.saveRule(invalid) }
            }
        }
        repository.saveRule(rule(RuleTarget.Custom(), RuleType.MAX_GOAL, 3).copy(targetLabel = "Coffee"))
        assertThat(dao.rows).hasSize(1)
    }

    @Test
    fun `delete removes the rule with its entries, archive keeps it`() = runTest {
        val id = repository.saveRule(rule(RuleTarget.Custom(), RuleType.MIN_GOAL, 1).copy(targetLabel = "Vitamin"))
        repository.setArchived(id, 42)
        assertThat(repository.observeRule(id).first()?.archivedAt).isEqualTo(42)
        repository.deleteRule(id)
        assertThat(dao.deletedEntriesOf).containsExactly(id)
        assertThat(dao.rows).isEmpty()
    }

    private fun rule(target: RuleTarget, type: RuleType, minutes: Int) =
        UsageRule(id = 0, target = target, type = type, amount = minutes, activeDays = DayOfWeek.entries.toSet())

    private companion object {
        val DAY: LocalDate = LocalDate.of(2026, 12, 1)
    }

    private class FakeUsageRuleDao : UsageRuleDao {
        val rows = linkedMapOf<Long, UsageRuleEntity>()
        val changes = MutableStateFlow(0)
        private var nextId = 1L

        override fun observeAll(): Flow<List<UsageRuleEntity>> = changes.map { rows.values.toList() }
        override suspend fun all(): List<UsageRuleEntity> = rows.values.toList()
        override fun observeById(id: Long): Flow<UsageRuleEntity?> = changes.map { rows[id] }
        override fun observeForCategory(categoryId: Long): Flow<List<UsageRuleEntity>> =
            changes.map { rows.values.filter { it.targetCategoryId == categoryId } }

        override suspend fun upsert(rule: UsageRuleEntity): Long {
            changes.value++
            if (rule.id == 0L) {
                val id = nextId++
                rows[id] = rule.copy(id = id)
                return id
            }
            rows[rule.id] = rule
            return -1 // like Room's @Upsert on update
        }

        override suspend fun delete(id: Long) {
            rows.remove(id)
            changes.value++
        }

        override suspend fun deleteForApp(packageName: String) {
            rows.values.removeAll { it.targetPackage == packageName }
            changes.value++
        }

        val deletedEntriesOf = mutableListOf<Long>()

        override suspend fun deleteEntriesOf(id: Long) {
            deletedEntriesOf += id
        }

        override suspend fun setArchivedAt(id: Long, archivedAt: Long?) {
            rows[id] = rows.getValue(id).copy(archivedAt = archivedAt)
            changes.value++
        }
    }
}
