package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.data.mapping.toEntity
import com.vkoukoutsas.taskmonium.core.data.mapping.toUsageRule
import com.vkoukoutsas.taskmonium.core.database.dao.UsageRuleDao
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject

/** Goals and limits (GOAL epic). */
interface UsageRuleRepository {
    fun observeRules(): Flow<List<UsageRule>>

    fun observeRule(id: Long): Flow<UsageRule?>

    /** Rules targeting a category: what deleting it affects (CAT-07). */
    fun observeRulesForCategory(categoryId: Long): Flow<List<UsageRule>>

    /**
     * Insert (id = 0) or update; returns the id. A new rule gets a [UsageRule.uid]. Rejects an invalid rule
     * ([UsageRule.problems], GOAL-02/11) with [IllegalArgumentException]; a category that doesn't exist fails the FK.
     */
    suspend fun saveRule(rule: UsageRule): Long

    suspend fun deleteRule(id: Long)
}

internal class DefaultUsageRuleRepository @Inject constructor(private val ruleDao: UsageRuleDao) :
    UsageRuleRepository {
    override fun observeRules(): Flow<List<UsageRule>> =
        ruleDao.observeAll().map { list -> list.mapNotNull { it.toUsageRule() } }

    override fun observeRule(id: Long): Flow<UsageRule?> = ruleDao.observeById(id).map { it?.toUsageRule() }

    override fun observeRulesForCategory(categoryId: Long): Flow<List<UsageRule>> =
        ruleDao.observeForCategory(categoryId).map { list -> list.mapNotNull { it.toUsageRule() } }

    override suspend fun saveRule(rule: UsageRule): Long {
        val problems = rule.problems()
        require(problems.isEmpty()) { "Invalid rule: $problems" }
        val withUid = if (rule.uid.isBlank()) rule.copy(uid = UUID.randomUUID().toString()) else rule
        val rowId = ruleDao.upsert(withUid.toEntity())
        return if (rule.id == 0L) rowId else rule.id // @Upsert returns -1 for an update
    }

    override suspend fun deleteRule(id: Long) = ruleDao.delete(id)
}
