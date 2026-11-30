package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.AppDayUsageRow
import com.vkoukoutsas.taskmonium.core.database.model.DayTotalRow
import com.vkoukoutsas.taskmonium.core.database.model.MonthTotalRow
import com.vkoukoutsas.taskmonium.core.database.model.RangeTotalRow
import kotlinx.coroutines.flow.Flow

/**
 * RANGE-12 "opens": row `s` is a genuine start unless a piece of the same app ends exactly where it starts (a midnight
 * split or an ingestion cutoff). The day bound keeps the lookup on the (package_name, day_epoch) index.
 */
private const val IS_START =
    """NOT EXISTS (SELECT 1 FROM usage_sessions p
                   WHERE p.package_name = s.package_name
                     AND p.day_epoch BETWEEN s.day_epoch - 1 AND s.day_epoch
                     AND p.end_ms = s.start_ms)"""

/** Opens in a range: genuine starts that lie inside `[fromMs, toMs)` (sessions running into it don't count). */
private const val OPENS_IN_RANGE = "SUM(CASE WHEN s.start_ms >= :fromMs AND $IS_START THEN 1 ELSE 0 END)"

/** Opens on recorded days: every genuine start. */
private const val OPENS = "SUM(CASE WHEN $IS_START THEN 1 ELSE 0 END)"

// One DAO per table: the session queries (day, range, month, ingestion) belong together.
@Suppress("TooManyFunctions")
@Dao
interface UsageSessionDao {

    /**
     * Ingestion is idempotent: it recomputes everything from [cutoffMillis] on from raw events and REPLACES it
     * (TRK-14). Stored time before the cutoff is never touched: sessions starting at or after it are deleted and a
     * session spanning it is trimmed to end there. [sessions] must all start at or after the cutoff.
     * Re-running it (worker + UI refresh at the same time, a retry) never double-counts.
     *
     * [minDayEpoch] only bounds the scan on the day_epoch index; pass a margin below the cutoff's local day, because
     * a session's day was recorded in the zone current at the time.
     */
    @Transaction
    suspend fun replaceFrom(cutoffMillis: Long, minDayEpoch: Long, sessions: List<UsageSessionEntity>) {
        deleteStartingFrom(cutoffMillis, minDayEpoch)
        trimSpanning(cutoffMillis, minDayEpoch)
        insertAll(sessions)
    }

    @Query("DELETE FROM usage_sessions WHERE day_epoch >= :minDayEpoch AND start_ms >= :cutoffMillis")
    suspend fun deleteStartingFrom(cutoffMillis: Long, minDayEpoch: Long)

    @Query(
        """
        UPDATE usage_sessions SET end_ms = :cutoffMillis
        WHERE day_epoch >= :minDayEpoch AND start_ms < :cutoffMillis AND end_ms > :cutoffMillis
        """,
    )
    suspend fun trimSpanning(cutoffMillis: Long, minDayEpoch: Long)

    @Insert
    suspend fun insertAll(sessions: List<UsageSessionEntity>)

    /** End of the latest stored session, null when empty. Bounds a refresh whose data provenance is unknown. */
    @Query("SELECT MAX(end_ms) FROM usage_sessions")
    suspend fun latestSessionEnd(): Long?

    // --- Recorded days (day_epoch = the date in the zone current when the session was recorded) ------------------
    // Used for daily rule evaluation and categories. Screens use the range queries below (RANGE-11).

    /** Per-app totals for one day, with metadata. Excluded apps are included (flagged) so Settings can list them. */
    @Query(
        """
        SELECT s.package_name AS packageName,
               SUM(s.end_ms - s.start_ms) AS foregroundMs,
               """ + OPENS + """ AS sessionCount,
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

    /** Total (non-excluded) usage per recorded day in [fromDayEpoch, toDayEpoch]. Days without usage are absent. */
    @Query(
        """
        SELECT s.day_epoch AS dayEpoch,
               SUM(s.end_ms - s.start_ms) AS foregroundMs,
               """ + OPENS + """ AS sessionCount
        FROM usage_sessions s
        LEFT JOIN apps a ON a.package_name = s.package_name
        WHERE s.day_epoch BETWEEN :fromDayEpoch AND :toDayEpoch
          AND COALESCE(a.user_excluded, a.excluded_by_default, 0) = 0
        GROUP BY s.day_epoch
        ORDER BY s.day_epoch
        """,
    )
    fun observeDayTotals(fromDayEpoch: Long, toDayEpoch: Long): Flow<List<DayTotalRow>>

    /** One app's usage per recorded day in [fromDayEpoch, toDayEpoch]. */
    @Query(
        """
        SELECT s.day_epoch AS dayEpoch,
               SUM(s.end_ms - s.start_ms) AS foregroundMs,
               """ + OPENS + """ AS sessionCount
        FROM usage_sessions s
        WHERE s.package_name = :packageName AND s.day_epoch BETWEEN :fromDayEpoch AND :toDayEpoch
        GROUP BY s.day_epoch
        ORDER BY s.day_epoch
        """,
    )
    fun observeAppDayTotals(packageName: String, fromDayEpoch: Long, toDayEpoch: Long): Flow<List<DayTotalRow>>

    @Query("SELECT * FROM usage_sessions WHERE package_name = :packageName AND day_epoch = :dayEpoch ORDER BY start_ms")
    fun observeSessions(packageName: String, dayEpoch: Long): Flow<List<UsageSessionEntity>>

    // --- Ranges (RANGE-02/11) ---------------------------------------------------------------------------------------
    // Any `[fromMs, toMs)` window in the viewing zone. Sessions crossing an edge count only their part inside:
    // MIN(end, to) - MAX(start, from). An empty window (from = to) matches nothing.
    // [fromDay, toDay] bound the scan on the day_epoch index; callers pass a day of margin on both sides because a
    // session's day was recorded in the zone current at the time.
    // `packageName = NULL` means "all non-excluded apps"; a package name means "that app only, even if hidden".

    /** Per-app clipped totals for a range, with metadata; excluded apps included (flagged) like the day query. */
    @Query(
        """
        SELECT s.package_name AS packageName,
               SUM(MIN(s.end_ms, :toMs) - MAX(s.start_ms, :fromMs)) AS foregroundMs,
               """ + OPENS_IN_RANGE + """ AS sessionCount,
               MAX(MIN(s.end_ms, :toMs)) AS lastUsedMs,
               a.label AS label,
               a.system_category AS systemCategory,
               a.is_installed AS isInstalled,
               a.category_id AS categoryId,
               COALESCE(a.user_excluded, a.excluded_by_default, 0) AS isExcluded
        FROM usage_sessions s
        LEFT JOIN apps a ON a.package_name = s.package_name
        WHERE s.day_epoch BETWEEN :fromDay AND :toDay
          AND s.end_ms > :fromMs AND s.start_ms < :toMs AND :fromMs < :toMs
        GROUP BY s.package_name
        ORDER BY foregroundMs DESC
        """,
    )
    fun observeAppUsageInRange(fromMs: Long, toMs: Long, fromDay: Long, toDay: Long): Flow<List<AppDayUsageRow>>

    /** Clipped total, opens and longest session for a range. */
    @Query(
        """
        SELECT COALESCE(SUM(MIN(s.end_ms, :toMs) - MAX(s.start_ms, :fromMs)), 0) AS foregroundMs,
               COALESCE(""" + OPENS_IN_RANGE + """, 0) AS sessionCount,
               COALESCE(MAX(MIN(s.end_ms, :toMs) - MAX(s.start_ms, :fromMs)), 0) AS longestMs
        FROM usage_sessions s
        LEFT JOIN apps a ON a.package_name = s.package_name
        WHERE s.day_epoch BETWEEN :fromDay AND :toDay
          AND s.end_ms > :fromMs AND s.start_ms < :toMs AND :fromMs < :toMs
          AND CASE WHEN :packageName IS NULL
                   THEN COALESCE(a.user_excluded, a.excluded_by_default, 0) = 0
                   ELSE s.package_name = :packageName END
        """,
    )
    fun observeTotalInRange(
        fromMs: Long,
        toMs: Long,
        fromDay: Long,
        toDay: Long,
        packageName: String?,
    ): Flow<RangeTotalRow>

    /** Raw (unclipped) sessions overlapping a range, for hour/day buckets and session lists. */
    @Query(
        """
        SELECT s.* FROM usage_sessions s
        LEFT JOIN apps a ON a.package_name = s.package_name
        WHERE s.day_epoch BETWEEN :fromDay AND :toDay
          AND s.end_ms > :fromMs AND s.start_ms < :toMs AND :fromMs < :toMs
          AND CASE WHEN :packageName IS NULL
                   THEN COALESCE(a.user_excluded, a.excluded_by_default, 0) = 0
                   ELSE s.package_name = :packageName END
        ORDER BY s.start_ms
        """,
    )
    fun observeSessionsInRange(
        fromMs: Long,
        toMs: Long,
        fromDay: Long,
        toDay: Long,
        packageName: String?,
    ): Flow<List<UsageSessionEntity>>

    /**
     * Totals per RECORDED calendar month in [fromDay, toDay]. day_epoch is a LOCAL date's epoch day, so reading it as
     * a UTC date gives back exactly that local date. Screens use clipped range totals per month instead (RANGE-11).
     */
    @Query(
        """
        SELECT CAST(strftime('%Y', s.day_epoch * 86400, 'unixepoch') AS INTEGER) AS year,
               CAST(strftime('%m', s.day_epoch * 86400, 'unixepoch') AS INTEGER) AS month,
               SUM(s.end_ms - s.start_ms) AS foregroundMs,
               """ + OPENS + """ AS sessionCount
        FROM usage_sessions s
        LEFT JOIN apps a ON a.package_name = s.package_name
        WHERE s.day_epoch BETWEEN :fromDay AND :toDay
          AND CASE WHEN :packageName IS NULL
                   THEN COALESCE(a.user_excluded, a.excluded_by_default, 0) = 0
                   ELSE s.package_name = :packageName END
        GROUP BY year, month
        ORDER BY year, month
        """,
    )
    fun observeMonthTotals(fromDay: Long, toDay: Long, packageName: String?): Flow<List<MonthTotalRow>>

    /** Earliest day we have data for (history start), null when empty. */
    @Query("SELECT MIN(day_epoch) FROM usage_sessions")
    fun observeFirstDay(): Flow<Long?>

    // TODO(DATA-02): delete sessions older than the retention setting (default: keep forever).
}
