package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.data.mapping.toEntity
import com.vkoukoutsas.taskmonium.core.data.mapping.toUsageRule
import com.vkoukoutsas.taskmonium.core.data.mapping.toUsageRules
import com.vkoukoutsas.taskmonium.core.database.dao.UsageRuleDao
import com.vkoukoutsas.taskmonium.core.datastore.UserPreferencesDataSource
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.combinedPartProblems
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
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
     * CMB-01: a combined goal is saved with its parts in one transaction; its parts must exist and be valid parts
     * ([combinedPartProblems]).
     */
    suspend fun saveRule(rule: UsageRule): Long

    /**
     * Deletes the rule and, for a custom goal, everything logged for it (D8), in one transaction. CMB-03: a combined
     * goal that used it as a part is paused with its other part; a combined goal's own parts (part-only) go with it.
     */
    suspend fun deleteRule(id: Long)

    /** CUS-10: archive at [archivedAtMillis], or restore with null. Entries are kept either way. */
    suspend fun setArchived(id: Long, archivedAtMillis: Long?)

    /** GOAL-15: the user's order as rule uids, first = top; empty until the user reorders. Unknown uids are ignored. */
    fun observeRuleOrder(): Flow<List<String>>

    suspend fun setRuleOrder(uids: List<String>)
}

internal class DefaultUsageRuleRepository @Inject constructor(
    private val ruleDao: UsageRuleDao,
    private val preferences: UserPreferencesDataSource,
) : UsageRuleRepository {
    override fun observeRuleOrder(): Flow<List<String>> = preferences.ruleOrder

    override suspend fun setRuleOrder(uids: List<String>) = preferences.setRuleOrder(uids)

    override fun observeRules(): Flow<List<UsageRule>> =
        combine(ruleDao.observeAll(), ruleDao.observeParts()) { rules, parts -> rules.toUsageRules(parts) }

    override fun observeRule(id: Long): Flow<UsageRule?> =
        combine(ruleDao.observeById(id), ruleDao.observeParts()) { rule, parts ->
            rule?.let { listOf(it).toUsageRules(parts).firstOrNull() }
        }

    override fun observeRulesForCategory(categoryId: Long): Flow<List<UsageRule>> =
        ruleDao.observeForCategory(categoryId).map { list -> list.mapNotNull { it.toUsageRule() } }

    override suspend fun saveRule(rule: UsageRule): Long {
        val problems = rule.problems()
        require(problems.isEmpty()) { "Invalid rule: $problems" }
        // GOAL-10: a new goal records when it was made; an edit keeps the stored time (null before schema 11).
        val createdAt = rule.createdAt
            ?: if (rule.id == 0L) System.currentTimeMillis() else ruleDao.observeById(rule.id).first()?.createdAtMs
        val withUid = rule.copy(
            uid = rule.uid.ifBlank { UUID.randomUUID().toString() },
            createdAt = createdAt,
        )
        val combined = rule.target as? RuleTarget.Combined
        val rowId = if (combined != null) {
            val rules = ruleDao.all().toUsageRules(ruleDao.allParts()).associateBy { it.uid }
            val partProblems = combinedPartProblems(combined.partUids.map { rules[it] })
            require(partProblems.isEmpty() && withUid.uid !in combined.partUids) { "Invalid parts: $partProblems" }
            ruleDao.upsertCombined(withUid.toEntity(), combined.partUids)
        } else {
            ruleDao.upsert(withUid.toEntity())
        }
        return if (rule.id == 0L) rowId else rule.id // @Upsert returns -1 for an update
    }

    override suspend fun deleteRule(id: Long) = ruleDao.deleteWithEntries(id)

    override suspend fun setArchived(id: Long, archivedAtMillis: Long?) = ruleDao.setArchivedAt(id, archivedAtMillis)
}
