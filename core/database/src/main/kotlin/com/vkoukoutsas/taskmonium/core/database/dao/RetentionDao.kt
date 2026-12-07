package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction

/**
 * DATA-02: removes screen-time history older than the kept window, for every device. Goals, goal history,
 * achievements, categories and fitness data are kept.
 */
@Dao
interface RetentionDao {
    @Query("DELETE FROM usage_sessions WHERE day_epoch < :firstKeptDay")
    suspend fun deleteSessionsBefore(firstKeptDay: Long): Int

    @Query("DELETE FROM retained_daily_totals WHERE day_epoch < :firstKeptDay")
    suspend fun deleteTotalsBefore(firstKeptDay: Long): Int

    @Query("DELETE FROM unlock_events WHERE at_ms < :firstKeptMs")
    suspend fun deleteUnlocksBefore(firstKeptMs: Long): Int

    /** Returns the number of rows removed. */
    @Transaction
    suspend fun deleteBefore(firstKeptDay: Long, firstKeptMs: Long): Int =
        deleteSessionsBefore(firstKeptDay) + deleteTotalsBefore(firstKeptDay) + deleteUnlocksBefore(firstKeptMs)
}
