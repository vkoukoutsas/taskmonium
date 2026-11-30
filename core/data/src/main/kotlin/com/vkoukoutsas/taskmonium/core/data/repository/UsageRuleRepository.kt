package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.data.mapping.toEntity
import com.vkoukoutsas.taskmonium.core.data.mapping.toUsageRule
import com.vkoukoutsas.taskmonium.core.database.dao.UsageRuleDao
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** Goals and limits (GOAL epic). */
interface UsageRuleRepository {
    fun observeRules(): Flow<List<UsageRule>>

    /** Insert (id = 0) or update. Returns the id. */
    suspend fun saveRule(rule: UsageRule): Long
    suspend fun deleteRule(id: Long)
}

internal class DefaultUsageRuleRepository @Inject constructor(
    private val ruleDao: UsageRuleDao,
) : UsageRuleRepository {
    override fun observeRules(): Flow<List<UsageRule>> =
        ruleDao.observeAll().map { list -> list.mapNotNull { it.toUsageRule() } }

    override suspend fun saveRule(rule: UsageRule): Long = ruleDao.upsert(rule.toEntity())

    override suspend fun deleteRule(id: Long) = ruleDao.delete(id)
}
