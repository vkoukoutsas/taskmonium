package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UsageRuleDao {
    @Query("SELECT * FROM usage_rules ORDER BY id")
    fun observeAll(): Flow<List<UsageRuleEntity>>

    @Upsert
    suspend fun upsert(rule: UsageRuleEntity): Long

    @Query("DELETE FROM usage_rules WHERE id = :id")
    suspend fun delete(id: Long)

    /** Deleting an app's/category's rules when the target disappears (GOAL-02). */
    @Query("DELETE FROM usage_rules WHERE target_type = :targetType AND target_value = :targetValue")
    suspend fun deleteForTarget(targetType: String, targetValue: String)
}
