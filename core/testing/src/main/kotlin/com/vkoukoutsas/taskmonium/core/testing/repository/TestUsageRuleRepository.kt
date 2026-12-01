package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** In-memory fake with the real repository's validation and uid assignment. */
class TestUsageRuleRepository : UsageRuleRepository {
    private val rules = MutableStateFlow<List<UsageRule>>(emptyList())
    private var nextId = 1L

    fun current(): List<UsageRule> = rules.value

    override fun observeRules(): Flow<List<UsageRule>> = rules

    override fun observeRule(id: Long): Flow<UsageRule?> = rules.map { list -> list.firstOrNull { it.id == id } }

    override fun observeRulesForCategory(categoryId: Long): Flow<List<UsageRule>> =
        rules.map { list -> list.filter { it.target == RuleTarget.CategoryTarget(categoryId) } }

    override suspend fun saveRule(rule: UsageRule): Long {
        require(rule.problems().isEmpty()) { "Invalid rule: ${rule.problems()}" }
        if (rule.id == 0L) {
            val id = nextId++
            rules.update { it + rule.copy(id = id, uid = rule.uid.ifBlank { "uid-$id" }) }
            return id
        }
        rules.update { list -> list.map { if (it.id == rule.id) rule else it } }
        return rule.id
    }

    override suspend fun deleteRule(id: Long) = rules.update { list -> list.filterNot { it.id == id } }

    override suspend fun setArchived(id: Long, archivedAtMillis: Long?) = rules.update { list ->
        list.map { if (it.id == id) it.copy(archivedAt = archivedAtMillis) else it }
    }

    private val order = MutableStateFlow<List<String>>(emptyList())

    override fun observeRuleOrder(): Flow<List<String>> = order

    override suspend fun setRuleOrder(uids: List<String>) {
        order.value = uids
    }

    /** What CategoryDao.deleteWithRules does to the rules (CAT-07). */
    fun resolveCategoryDeletion(categoryId: Long, categoryName: String, deleteRules: Boolean) = rules.update { list ->
        val target = RuleTarget.CategoryTarget(categoryId)
        if (deleteRules) {
            list.filterNot { it.target == target }
        } else {
            list.map {
                if (it.target == target) {
                    it.copy(target = RuleTarget.NoTarget, enabled = false, targetLabel = categoryName)
                } else {
                    it
                }
            }
        }
    }
}
