package com.vkoukoutsas.taskmonium.core.data.repository

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.dao.UsageRuleDao
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.DayOfWeek

/** GOAL-02 / GOAL-11: validation on save, uid assignment and the typed-target mapping. */
class UsageRuleRepositoryTest {
    private val dao = FakeUsageRuleDao()
    private val repository = DefaultUsageRuleRepository(dao)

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
        assertThat(repository.saveRule(saved.copy(minutesPerDay = 150))).isEqualTo(id)
        assertThat(repository.observeRule(id).first()).isEqualTo(saved.copy(minutesPerDay = 150))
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

    private fun rule(target: RuleTarget, type: RuleType, minutes: Int) =
        UsageRule(id = 0, target = target, type = type, minutesPerDay = minutes, activeDays = DayOfWeek.entries.toSet())

    private class FakeUsageRuleDao : UsageRuleDao {
        val rows = linkedMapOf<Long, UsageRuleEntity>()
        val changes = MutableStateFlow(0)
        private var nextId = 1L

        override fun observeAll(): Flow<List<UsageRuleEntity>> = changes.map { rows.values.toList() }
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
    }
}
