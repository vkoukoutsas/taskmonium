package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.vkoukoutsas.taskmonium.core.database.entity.RulePartEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
@Suppress("TooManyFunctions") // rules and their combined-goal parts (CMB-01) change together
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

    /** CMB-01: every combined goal's parts, in order. */
    @Query("SELECT * FROM rule_parts ORDER BY combined_uid, position")
    fun observeParts(): Flow<List<RulePartEntity>>

    @Query("SELECT * FROM rule_parts ORDER BY combined_uid, position")
    suspend fun allParts(): List<RulePartEntity>

    @Upsert
    suspend fun upsert(rule: UsageRuleEntity): Long

    @Insert
    suspend fun insertParts(parts: List<RulePartEntity>)

    @Query("DELETE FROM rule_parts WHERE combined_uid = :combinedUid")
    suspend fun deletePartsOf(combinedUid: String)

    /** CMB-01: a combined goal and its parts in one transaction; the parts replace the old ones. */
    @Transaction
    suspend fun upsertCombined(rule: UsageRuleEntity, partUids: List<String>): Long {
        val rowId = upsert(rule)
        deletePartsOf(rule.uid)
        insertParts(partUids.mapIndexed { position, part -> RulePartEntity(rule.uid, part, position) })
        return rowId
    }

    @Query("DELETE FROM usage_rules WHERE id = :id")
    suspend fun delete(id: Long)

    /** Deleting an app's rules (DNT-04 erases them with the app). */
    @Query("DELETE FROM usage_rules WHERE target_type = 'APP' AND target_package = :packageName")
    suspend fun deleteForApp(packageName: String)

    /** CUS-03: entries logged for a rule (custom goals only have any). */
    @Query("DELETE FROM goal_entries WHERE rule_uid = (SELECT uid FROM usage_rules WHERE id = :id)")
    suspend fun deleteEntriesOf(id: Long)

    /** CMB-03: combined goals that use rule [id] as a part are paused (a draft with the other part). */
    @Query(
        "UPDATE usage_rules SET enabled = 0 WHERE uid IN (SELECT combined_uid FROM rule_parts " +
            "WHERE part_uid = (SELECT uid FROM usage_rules WHERE id = :id))",
    )
    suspend fun pauseCombinedUsing(id: Long)

    /** CMB-01: what was logged for the parts made inside combined goal [id]. */
    @Query(
        "DELETE FROM goal_entries WHERE rule_uid IN (SELECT r.uid FROM usage_rules r " +
            "JOIN rule_parts p ON p.part_uid = r.uid " +
            "WHERE r.part_only = 1 AND p.combined_uid = (SELECT uid FROM usage_rules WHERE id = :id))",
    )
    suspend fun deletePartOnlyEntriesOf(id: Long)

    /** CMB-01: the parts made inside combined goal [id]; they have no life of their own. */
    @Query(
        "DELETE FROM usage_rules WHERE part_only = 1 AND uid IN (SELECT part_uid FROM rule_parts " +
            "WHERE combined_uid = (SELECT uid FROM usage_rules WHERE id = :id))",
    )
    suspend fun deletePartOnlyOf(id: Long)

    /** The links of rule [id], as a part and as a combined goal (the foreign keys cascade too). */
    @Query(
        "DELETE FROM rule_parts WHERE combined_uid = (SELECT uid FROM usage_rules WHERE id = :id) " +
            "OR part_uid = (SELECT uid FROM usage_rules WHERE id = :id)",
    )
    suspend fun deleteLinksOf(id: Long)

    /**
     * CUS-03 (D8): a rule and everything logged for it, in one transaction. CMB-03: a combined goal that used it as a
     * part is paused with its other part; deleting a combined goal also deletes the parts made inside it.
     */
    @Transaction
    suspend fun deleteWithEntries(id: Long) {
        pauseCombinedUsing(id)
        deletePartOnlyEntriesOf(id)
        deletePartOnlyOf(id)
        deleteEntriesOf(id)
        deleteLinksOf(id)
        delete(id)
    }

    /** CUS-10: archive (epoch millis) or restore (null). */
    @Query("UPDATE usage_rules SET archived_at = :archivedAt WHERE id = :id")
    suspend fun setArchivedAt(id: Long, archivedAt: Long?)
}
