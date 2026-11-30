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
}
