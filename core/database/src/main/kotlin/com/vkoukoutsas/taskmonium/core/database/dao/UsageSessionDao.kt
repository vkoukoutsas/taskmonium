package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.AppDayUsageRow
import com.vkoukoutsas.taskmonium.core.database.model.DayBoundsRow
import com.vkoukoutsas.taskmonium.core.database.model.RangeTotalRow
import kotlinx.coroutines.flow.Flow

/**
 * Opens in a range: genuine starts (`is_start`, see [CONTINUES_A_PIECE]) that lie inside `[fromMs, toMs)`; sessions
 * running into it don't count. ARCH-03 C: the flag is stored, so this no longer runs a sub-query per row.
 */
private const val OPENS_IN_RANGE = "SUM(CASE WHEN s.start_ms >= :fromMs AND s.is_start = 1 THEN 1 ELSE 0 END)"

/** Schema 9: rows recorded by this phone, the only ones ingestion rebuilds and the views show (DATA-10 later). */
private const val LOCAL = "device_id IS NULL"

/** DATA-10: the device filter of the range reads. `deviceId` NULL = this phone, unless `allDevices`. */
private const val DEVICE_MATCH =
    "(:allDevices OR (:deviceId IS NULL AND s.device_id IS NULL) OR s.device_id = :deviceId)"

/** A session's content without its row id, for the ARCH-06 "anything changed?" comparison. */
private fun UsageSessionEntity.key(): String = "$packageName|$startMillis|$endMillis|$dayEpoch"

// One DAO per table: the session queries (range, ingestion, the ARCH-03 start flag) belong together.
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

    @Query(
        "SELECT * FROM usage_sessions WHERE day_epoch >= :minDayEpoch AND start_ms >= :cutoffMillis AND " + LOCAL,
    )
    suspend fun sessionsStartingFrom(cutoffMillis: Long, minDayEpoch: Long): List<UsageSessionEntity>

    @Query(
        """
        SELECT COUNT(*) FROM usage_sessions
        WHERE day_epoch >= :minDayEpoch AND start_ms < :cutoffMillis AND end_ms > :cutoffMillis
          AND device_id IS NULL
        """,
    )
    suspend fun countSpanning(cutoffMillis: Long, minDayEpoch: Long): Int

    @Query(
        "DELETE FROM usage_sessions WHERE day_epoch >= :minDayEpoch AND start_ms >= :cutoffMillis AND " + LOCAL,
    )
    suspend fun deleteStartingFrom(cutoffMillis: Long, minDayEpoch: Long)

    @Query(
        """
        UPDATE usage_sessions SET end_ms = :cutoffMillis
        WHERE day_epoch >= :minDayEpoch AND start_ms < :cutoffMillis AND end_ms > :cutoffMillis
          AND device_id IS NULL
        """,
    )
    suspend fun trimSpanning(cutoffMillis: Long, minDayEpoch: Long)

    /**
     * Inserts [sessions] and sets `is_start` on every row whose predecessor may have changed: the days of the new rows
     * and the day after (a piece split at midnight continues there). Use this, not [insertRaw].
     */
    @Transaction
    suspend fun insertAll(sessions: List<UsageSessionEntity>) {
        if (sessions.isEmpty()) return
        insertRaw(sessions)
        markStarts(sessions.minOf { it.dayEpoch }, sessions.maxOf { it.dayEpoch } + 1)
    }

    @Insert
    suspend fun insertRaw(sessions: List<UsageSessionEntity>)

    /** ARCH-03 C: recomputes `is_start` for the rows of days [fromDay]..[toDay] (same rule as MIGRATION_5_6). */
    @Query(
        "UPDATE usage_sessions SET is_start = CASE WHEN " + CONTINUES_A_PIECE + " THEN 0 ELSE 1 END " +
            "WHERE day_epoch BETWEEN :fromDay AND :toDay",
    )
    suspend fun markStarts(fromDay: Long, toDay: Long)

    /**
     * End of the latest stored session, null when empty. Bounds a refresh whose data provenance is unknown.
     * ARCH-15: scans only the newest days on the day_epoch index. Two days of margin: a later session recorded in a
     * zone up to 26 h behind can carry an earlier day.
     */
    @Query(
        """
        SELECT MAX(end_ms) FROM usage_sessions
        WHERE day_epoch >= (SELECT MAX(day_epoch) FROM usage_sessions WHERE device_id IS NULL) - 2
          AND device_id IS NULL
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
        WHERE s.day_epoch BETWEEN :fromDay AND :toDay AND """ + DEVICE_MATCH + """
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
        allDevices: Boolean = false,
        deviceId: String? = null,
    ): Flow<List<AppDayUsageRow>>

    /** Clipped total, opens and longest session for a range. */
    @Query(
        """
        SELECT COALESCE(SUM(MIN(s.end_ms, :toMs) - MAX(s.start_ms, :fromMs)), 0) AS foregroundMs,
               COALESCE(""" + OPENS_IN_RANGE + """, 0) AS sessionCount,
               COALESCE(MAX(MIN(s.end_ms, :toMs) - MAX(s.start_ms, :fromMs)), 0) AS longestMs
        FROM usage_sessions s
        LEFT JOIN apps a ON a.package_name = s.package_name
        WHERE s.day_epoch BETWEEN :fromDay AND :toDay AND """ + DEVICE_MATCH + """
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
        allDevices: Boolean = false,
        deviceId: String? = null,
    ): Flow<RangeTotalRow>

    /** Raw (unclipped) sessions overlapping a range, for hour/day buckets and session lists. */
    @Query(
        """
        SELECT s.* FROM usage_sessions s
        LEFT JOIN apps a ON a.package_name = s.package_name
        WHERE s.day_epoch BETWEEN :fromDay AND :toDay AND """ + DEVICE_MATCH + """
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
        allDevices: Boolean = false,
        deviceId: String? = null,
    ): Flow<List<UsageSessionEntity>>

    /** Earliest day we have data for (history start), null when empty. */
    @Query(
        "SELECT MIN(s.day_epoch) FROM usage_sessions s WHERE " + DEVICE_MATCH,
    )
    fun observeFirstDay(allDevices: Boolean = false, deviceId: String? = null): Flow<Long?>

    // --- Export (DATA-01) ------------------------------------------------------------------------------------------

    /** First and last recorded day, both null when empty. */
    @Query("SELECT MIN(day_epoch) AS firstDay, MAX(day_epoch) AS lastDay FROM usage_sessions")
    suspend fun dayBounds(): DayBoundsRow

    /** Every session recorded for the days `[fromDay, toDay]` (one month of the export), by start time. */
    @Query(
        "SELECT * FROM usage_sessions WHERE day_epoch BETWEEN :fromDay AND :toDay ORDER BY start_ms, package_name",
    )
    suspend fun sessionsOfDays(fromDay: Long, toDay: Long): List<UsageSessionEntity>

    /** Start of the earliest stored session, null when empty. */
    @Query(
        "SELECT MIN(start_ms) FROM usage_sessions WHERE device_id IS NULL AND day_epoch <= " +
            "(SELECT MIN(day_epoch) FROM usage_sessions WHERE device_id IS NULL) + 2",
    )
    suspend fun earliestSessionStart(): Long?
}
