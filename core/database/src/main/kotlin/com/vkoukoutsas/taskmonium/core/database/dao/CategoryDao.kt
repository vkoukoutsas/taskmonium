package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sort_order, name COLLATE NOCASE")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE id = :id")
    fun observeById(id: Long): Flow<CategoryEntity?>

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM categories")
    suspend fun maxSortOrder(): Int

    @Upsert
    suspend fun upsert(category: CategoryEntity): Long

    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun delete(id: Long)

    /** Puts every still-uncategorized app declaring one of [systemCategories] into [categoryId]. */
    @Query(
        """
        UPDATE apps SET category_id = :categoryId
        WHERE category_id IS NULL AND system_category IN (:systemCategories)
        """,
    )
    suspend fun assignUncategorized(categoryId: Long, systemCategories: List<String>)

    /**
     * CAT-02: creates the default categories and their first assignments in one transaction, only while no category
     * exists. Returns false (and changes nothing) when categories already exist, e.g. on a retry after a crash
     * between this commit and the "seeded" flag.
     */
    @Transaction
    suspend fun seedIfEmpty(defaults: List<Pair<CategoryEntity, List<String>>>): Boolean {
        if (count() > 0) return false
        defaults.forEach { (category, systemCategories) ->
            val id = insert(category)
            if (systemCategories.isNotEmpty()) assignUncategorized(id, systemCategories)
        }
        return true
    }
}
