package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UsageRuleDao {
    @Query("SELECT * FROM usage_rules ORDER BY id")
    fun observeAll(): Flow<List<UsageRuleEntity>>

    @Query("SELECT * FROM usage_rules ORDER BY id")
    suspend fun all(): List<UsageRuleEntity>

    @Query("SELECT * FROM usage_rules WHERE id = :id")
    fun observeById(id: Long): Flow<UsageRuleEntity?>

    /** Rules a category deletion affects (CAT-07 confirm dialog). */
    @Query("SELECT * FROM usage_rules WHERE target_type = 'CATEGORY' AND target_category_id = :categoryId ORDER BY id")
    fun observeForCategory(categoryId: Long): Flow<List<UsageRuleEntity>>

    @Upsert
    suspend fun upsert(rule: UsageRuleEntity): Long

    @Query("DELETE FROM usage_rules WHERE id = :id")
    suspend fun delete(id: Long)

    /** Deleting an app's rules (DNT-04 erases them with the app). */
    @Query("DELETE FROM usage_rules WHERE target_type = 'APP' AND target_package = :packageName")
    suspend fun deleteForApp(packageName: String)

    /** CUS-03: entries logged for a rule (custom goals only have any). */
    @Query("DELETE FROM goal_entries WHERE rule_uid = (SELECT uid FROM usage_rules WHERE id = :id)")
    suspend fun deleteEntriesOf(id: Long)

    /** CUS-03 (D8): a rule and everything logged for it, in one transaction. */
    @Transaction
    suspend fun deleteWithEntries(id: Long) {
        deleteEntriesOf(id)
        delete(id)
    }

    /** CUS-10: archive (epoch millis) or restore (null). */
    @Query("UPDATE usage_rules SET archived_at = :archivedAt WHERE id = :id")
    suspend fun setArchivedAt(id: Long, archivedAt: Long?)
}
