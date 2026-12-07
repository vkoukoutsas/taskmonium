package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.vkoukoutsas.taskmonium.core.database.entity.GoalEntryEntity
import kotlinx.coroutines.flow.Flow

/** A custom goal's sum over some days, and the last day with an entry. */
data class GoalTotalRow(
    @ColumnInfo(name = "rule_uid") val ruleUid: String,
    val total: Long,
    @ColumnInfo(name = "last_day") val lastDay: Long,
)

/** CUS-02 / CUS-03: entries logged by hand for custom goals. Days are local epoch days, ranges inclusive. */
@Dao
interface GoalEntryDao {
    @Insert
    suspend fun insert(entry: GoalEntryEntity): Long

    /**
     * Totals per goal of the entries in `[fromDay, toDay]`. ARCH-15: the index is (rule_uid, day), so the goals are
     * walked one by one on it and each reads only its days, instead of scanning every entry.
     */
    @Query(
        """
        WITH RECURSIVE g(uid) AS (
            SELECT MIN(rule_uid) FROM goal_entries
            UNION ALL
            SELECT (SELECT MIN(e.rule_uid) FROM goal_entries e WHERE e.rule_uid > g.uid) FROM g WHERE g.uid IS NOT NULL
        )
        SELECT e.rule_uid, SUM(e.amount) AS total, MAX(e.day) AS last_day
        FROM g JOIN goal_entries e ON e.rule_uid = g.uid AND e.day >= :fromDay AND e.day <= :toDay
        GROUP BY e.rule_uid
        """,
    )
    fun observeTotals(fromDay: Long, toDay: Long): Flow<List<GoalTotalRow>>

    /** A goal's entries in `[fromDay, toDay]`, newest first. */
    @Query(
        "SELECT * FROM goal_entries WHERE rule_uid = :ruleUid AND day >= :fromDay AND day <= :toDay " +
            "ORDER BY day DESC, logged_at DESC, id DESC",
    )
    fun observeEntries(ruleUid: String, fromDay: Long, toDay: Long): Flow<List<GoalEntryEntity>>

    /** The newest entry of a goal in `[fromDay, toDay]`: what "−" and "undo" remove. */
    @Query(
        "SELECT * FROM goal_entries WHERE rule_uid = :ruleUid AND day >= :fromDay AND day <= :toDay " +
            "ORDER BY logged_at DESC, id DESC LIMIT 1",
    )
    suspend fun latest(ruleUid: String, fromDay: Long, toDay: Long): GoalEntryEntity?

    @Query("DELETE FROM goal_entries WHERE uid = :uid")
    suspend fun delete(uid: String)

    @Query("DELETE FROM goal_entries WHERE rule_uid = :ruleUid AND day = :day")
    suspend fun deleteDay(ruleUid: String, day: Long)

    /** DATA-01: every entry, for the export. */
    @Query("SELECT * FROM goal_entries ORDER BY day, logged_at, id")
    suspend fun all(): List<GoalEntryEntity>

    @Query("SELECT COUNT(*) FROM goal_entries WHERE rule_uid = :ruleUid")
    suspend fun count(ruleUid: String): Int

    /** "Set amount": the day's entries are replaced by one entry ([entry] null = the day becomes empty). */
    @Transaction
    suspend fun replaceDay(ruleUid: String, day: Long, entry: GoalEntryEntity?) {
        deleteDay(ruleUid, day)
        if (entry != null) insert(entry)
    }
}
