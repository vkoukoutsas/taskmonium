package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.vkoukoutsas.taskmonium.core.database.entity.RuleResultEntity
import kotlinx.coroutines.flow.Flow

/** GOAL-10: stored results. A final result is never rewritten ([insertNew]); a recalculation replaces ([replace]). */
@Dao
interface RuleResultDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(results: List<RuleResultEntity>): List<Long>

    @Upsert
    suspend fun replace(results: List<RuleResultEntity>)

    /** Results of [ruleUid] in [unit] whose window starts in `[fromDay, toDay]`, oldest first. */
    @Query(
        "SELECT * FROM rule_results WHERE rule_uid = :ruleUid AND unit = :unit " +
            "AND window_start_day BETWEEN :fromDay AND :toDay ORDER BY window_start_day",
    )
    fun observe(ruleUid: String, unit: String, fromDay: Long, toDay: Long): Flow<List<RuleResultEntity>>

    /** Every result of [unit] whose window ends in `[fromDay, toDay]`, for several goals at once. */
    @Query(
        "SELECT * FROM rule_results WHERE unit = :unit AND window_end_day BETWEEN :fromDay AND :toDay " +
            "ORDER BY rule_uid, window_start_day",
    )
    fun observeEnding(unit: String, fromDay: Long, toDay: Long): Flow<List<RuleResultEntity>>

    @Query("SELECT * FROM rule_results ORDER BY rule_uid, unit, window_start_day")
    suspend fun all(): List<RuleResultEntity>

    @Query("SELECT COUNT(*) FROM rule_results")
    suspend fun count(): Int
}
