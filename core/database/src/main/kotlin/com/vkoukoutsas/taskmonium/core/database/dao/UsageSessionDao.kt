package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.AppDayUsageRow
import com.vkoukoutsas.taskmonium.core.database.model.DayTotalRow
import kotlinx.coroutines.flow.Flow

@Dao
interface UsageSessionDao {

    /**
     * Ingestion is idempotent: it recomputes whole days from raw events and REPLACES them.
     * Re-running it (worker + UI refresh at the same time, a retry) never double-counts.
     */
    @Transaction
    suspend fun replaceFromDay(fromDayEpoch: Long, sessions: List<UsageSessionEntity>) {
        deleteFromDay(fromDayEpoch)
        insertAll(sessions)
    }

    @Query("DELETE FROM usage_sessions WHERE day_epoch >= :fromDayEpoch")
    suspend fun deleteFromDay(fromDayEpoch: Long)

    @Insert
    suspend fun insertAll(sessions: List<UsageSessionEntity>)

    /** Per-app totals for one day, with metadata. Excluded apps are included (flagged) so Settings can list them. */
    @Query(
        """
        SELECT s.package_name AS packageName,
               SUM(s.end_ms - s.start_ms) AS foregroundMs,
               COUNT(*) AS sessionCount,
               MAX(s.end_ms) AS lastUsedMs,
               a.label AS label,
               a.system_category AS systemCategory,
               a.is_installed AS isInstalled,
               a.category_id AS categoryId,
               COALESCE(a.user_excluded, a.excluded_by_default, 0) AS isExcluded
        FROM usage_sessions s
        LEFT JOIN apps a ON a.package_name = s.package_name
        WHERE s.day_epoch = :dayEpoch
        GROUP BY s.package_name
        ORDER BY foregroundMs DESC
        """,
    )
    fun observeAppUsageForDay(dayEpoch: Long): Flow<List<AppDayUsageRow>>

    /** Total (non-excluded) usage per day in [fromDayEpoch, toDayEpoch]. Days without usage are absent. */
    @Query(
        """
        SELECT s.day_epoch AS dayEpoch,
               SUM(s.end_ms - s.start_ms) AS foregroundMs,
               COUNT(*) AS sessionCount
        FROM usage_sessions s
        LEFT JOIN apps a ON a.package_name = s.package_name
        WHERE s.day_epoch BETWEEN :fromDayEpoch AND :toDayEpoch
          AND COALESCE(a.user_excluded, a.excluded_by_default, 0) = 0
        GROUP BY s.day_epoch
        ORDER BY s.day_epoch
        """,
    )
    fun observeDayTotals(fromDayEpoch: Long, toDayEpoch: Long): Flow<List<DayTotalRow>>

    /** One app's usage per day in [fromDayEpoch, toDayEpoch]. */
    @Query(
        """
        SELECT day_epoch AS dayEpoch,
               SUM(end_ms - start_ms) AS foregroundMs,
               COUNT(*) AS sessionCount
        FROM usage_sessions
        WHERE package_name = :packageName AND day_epoch BETWEEN :fromDayEpoch AND :toDayEpoch
        GROUP BY day_epoch
        ORDER BY day_epoch
        """,
    )
    fun observeAppDayTotals(packageName: String, fromDayEpoch: Long, toDayEpoch: Long): Flow<List<DayTotalRow>>

    @Query("SELECT * FROM usage_sessions WHERE package_name = :packageName AND day_epoch = :dayEpoch ORDER BY start_ms")
    fun observeSessions(packageName: String, dayEpoch: Long): Flow<List<UsageSessionEntity>>

    /** Earliest day we have data for (history start), null when empty. */
    @Query("SELECT MIN(day_epoch) FROM usage_sessions")
    fun observeFirstDay(): Flow<Long?>

    // TODO(DATA-02): delete sessions older than the retention setting (default: keep forever).
}
