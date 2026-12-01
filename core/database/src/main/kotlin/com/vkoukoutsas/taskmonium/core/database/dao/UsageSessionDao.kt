package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.AppDayUsageRow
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

/** A session's content without its row id, for the ARCH-06 "anything changed?" comparison. */
private fun UsageSessionEntity.key(): String = "$packageName|$startMillis|$endMillis|$dayEpoch"

// One DAO per table: the session queries (range, ingestion) belong together.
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
     *
     * ARCH-06: when the stored rows from the cutoff already equal [sessions] and none spans the cutoff, nothing is
     * written, so Room invalidates no query and the autoincrement id and WAL stay put. Returns whether it wrote.
     */
    @Transaction
    suspend fun replaceFrom(cutoffMillis: Long, minDayEpoch: Long, sessions: List<UsageSessionEntity>): Boolean {
        val unchanged = countSpanning(cutoffMillis, minDayEpoch) == 0 &&
            sessionsStartingFrom(cutoffMillis, minDayEpoch).map { it.key() }.sorted() ==
            sessions.map { it.key() }.sorted()
        if (unchanged) return false
        deleteStartingFrom(cutoffMillis, minDayEpoch)
        trimSpanning(cutoffMillis, minDayEpoch)
        insertAll(sessions)
        return true
    }

    @Query("SELECT * FROM usage_sessions WHERE day_epoch >= :minDayEpoch AND start_ms >= :cutoffMillis")
    suspend fun sessionsStartingFrom(cutoffMillis: Long, minDayEpoch: Long): List<UsageSessionEntity>

    @Query(
        """
        SELECT COUNT(*) FROM usage_sessions
        WHERE day_epoch >= :minDayEpoch AND start_ms < :cutoffMillis AND end_ms > :cutoffMillis
        """,
    )
    suspend fun countSpanning(cutoffMillis: Long, minDayEpoch: Long): Int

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

    /**
     * End of the latest stored session, null when empty. Bounds a refresh whose data provenance is unknown.
     * ARCH-15: scans only the newest days on the day_epoch index. Two days of margin: a later session recorded in a
     * zone up to 26 h behind can carry an earlier day.
     */
    @Query(
        """
        SELECT MAX(end_ms) FROM usage_sessions
        WHERE day_epoch >= (SELECT MAX(day_epoch) FROM usage_sessions) - 2
        """,
    )
    suspend fun latestSessionEnd(): Long?

    // --- Ranges (RANGE-02/11) ---------------------------------------------------------------------------------------
    // Any `[fromMs, toMs)` window in the viewing zone. Sessions crossing an edge count only their part inside:
    // MIN(end, to) - MAX(start, from). An empty window (from = to) matches nothing.
    // [fromDay, toDay] bound the scan on the day_epoch index; callers pass a day of margin on both sides because a
    // session's day was recorded in the zone current at the time.
    // `packageName = NULL` means "all non-excluded apps"; a package name means "that app only, even if hidden".

    /** Per-app clipped totals for a range, with metadata. Excluded apps only with [includeExcluded] (flagged). */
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
          AND (:includeExcluded OR COALESCE(a.user_excluded, a.excluded_by_default, 0) = 0)
        GROUP BY s.package_name
        ORDER BY foregroundMs DESC
        """,
    )
    fun observeAppUsageInRange(
        fromMs: Long,
        toMs: Long,
        fromDay: Long,
        toDay: Long,
        includeExcluded: Boolean,
    ): Flow<List<AppDayUsageRow>>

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

    /** Earliest day we have data for (history start), null when empty. */
    @Query("SELECT MIN(day_epoch) FROM usage_sessions")
    fun observeFirstDay(): Flow<Long?>

    // TODO(DATA-02): delete sessions older than the retention setting (default: keep forever).
}
