package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import kotlinx.coroutines.flow.Flow

// The rule updates of CAT-07 live here so deleteWithRules can run them in the category's transaction.
@Suppress("TooManyFunctions")
@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sort_order, name COLLATE NOCASE")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories WHERE id = :id")
    fun observeById(id: Long): Flow<CategoryEntity?>

    @Query("SELECT * FROM categories ORDER BY sort_order, name COLLATE NOCASE")
    suspend fun all(): List<CategoryEntity>

    /** DATA-06: the stable uid of a stored category, kept when it is edited. */
    @Query("SELECT uid FROM categories WHERE id = :id")
    suspend fun uidOf(id: Long): String?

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

    /**
     * CAT-07 "Disable": the rules stay as retargetable drafts. The FK is cleared and the category's name kept as label,
     * so the draft can say what it was about.
     */
    @Query(
        """
        UPDATE usage_rules SET enabled = 0, target_category_id = NULL, target_label = :categoryName
        WHERE target_type = 'CATEGORY' AND target_category_id = :categoryId
        """,
    )
    suspend fun disableRulesFor(categoryId: Long, categoryName: String)

    /** CMB-03: combined goals that use any of this category's rules as a part are paused before those rules go. */
    @Query(
        """
        UPDATE usage_rules SET enabled = 0
        WHERE uid IN (
            SELECT rp.combined_uid FROM rule_parts rp
            JOIN usage_rules r ON r.uid = rp.part_uid
            WHERE r.target_type = 'CATEGORY' AND r.target_category_id = :categoryId
        )
        """,
    )
    suspend fun pauseCombinedForCategory(categoryId: Long)

    @Query("DELETE FROM usage_rules WHERE target_type = 'CATEGORY' AND target_category_id = :categoryId")
    suspend fun deleteRulesFor(categoryId: Long)

    /**
     * CAT-07: deletes a category and resolves its rules in one transaction (both or nothing). Apps become
     * Uncategorized through the apps FK (SET NULL). No enabled rule is left pointing nowhere.
     */
    @Transaction
    suspend fun deleteWithRules(categoryId: Long, categoryName: String, deleteRules: Boolean) {
        if (deleteRules) {
            pauseCombinedForCategory(categoryId)
            deleteRulesFor(categoryId)
        } else {
            disableRulesFor(categoryId, categoryName)
        }
        delete(categoryId)
    }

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
