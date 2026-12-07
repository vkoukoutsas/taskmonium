package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.database.entity.TrackingPolicyEntity
import kotlinx.coroutines.flow.Flow

/** This phone's foreground time of one app on one day. */
data class AppDayRow(
    @ColumnInfo(name = "day_epoch") val dayEpoch: Long,
    @ColumnInfo(name = "foreground_ms") val foregroundMs: Long,
)

/**
 * DNT-01 / DNT-04 / DNT-07: tracking policies and the daily totals they keep. Every change of policy is one
 * transaction, so an app is either fully converted or left as it was.
 */
@Suppress("TooManyFunctions") // one statement per table a conversion touches
@Dao
interface PrivacyDao {
    @Query("SELECT * FROM tracking_policies ORDER BY package_name")
    fun observePolicies(): Flow<List<TrackingPolicyEntity>>

    @Query("SELECT * FROM tracking_policies")
    suspend fun policies(): List<TrackingPolicyEntity>

    @Query("SELECT * FROM tracking_policies WHERE package_name = :packageName")
    suspend fun policyOf(packageName: String): TrackingPolicyEntity?

    @Query("SELECT * FROM retained_daily_totals ORDER BY day_epoch, package_name")
    suspend fun allTotals(): List<RetainedDailyTotalEntity>

    @Query("SELECT * FROM retained_daily_totals WHERE day_epoch BETWEEN :fromDay AND :toDay")
    fun observeTotals(fromDay: Long, toDay: Long): Flow<List<RetainedDailyTotalEntity>>

    /**
     * DNT-04 "Keep daily totals": this phone's sessions of [packageName] become daily totals (added to any kept
     * earlier); every session, the app's stored metadata and category, and its own goals and their results are
     * deleted. Time after [now] is added by ingestion.
     */
    @Transaction
    suspend fun keepDailyTotals(packageName: String, now: Long) {
        addTotals(packageName, sessionDays(packageName))
        removeDetail(packageName)
        upsertPolicy(TrackingPolicyEntity(packageName, DAILY_TOTALS, effectiveMs = now, countedUntilMs = now))
    }

    /** DNT-04 "Erase and exclude": as [keepDailyTotals], and the totals go too; nothing is stored while it lasts. */
    @Transaction
    suspend fun eraseAndExclude(packageName: String, now: Long) {
        removeDetail(packageName)
        deleteTotals(packageName)
        upsertPolicy(TrackingPolicyEntity(packageName, EXCLUDE, effectiveMs = now, countedUntilMs = now))
    }

    /** DNT-07: detail is stored again from [now] on; totals kept so far stay. */
    @Transaction
    suspend fun trackAgain(packageName: String, now: Long) {
        if (policyOf(packageName) == null) return
        upsertPolicy(TrackingPolicyEntity(packageName, TRACKED, effectiveMs = now, countedUntilMs = now))
    }

    /** DNT-02: time ingestion counted for DAILY_TOTALS apps, and how far each is counted now. One transaction. */
    @Transaction
    suspend fun addCounted(totals: List<RetainedDailyTotalEntity>, countedUntil: Map<String, Long>) {
        totals.groupBy { it.packageName }.forEach { (pkg, rows) ->
            addTotals(pkg, rows.map { AppDayRow(it.dayEpoch, it.foregroundMs) })
        }
        countedUntil.forEach { (pkg, until) -> setCountedUntil(pkg, until) }
    }

    /** Adds [days] to what [packageName] has kept (several rows of one day are summed). */
    suspend fun addTotals(packageName: String, days: List<AppDayRow>) {
        if (days.isEmpty()) return
        val kept = totalsOf(packageName).associate { it.dayEpoch to it.foregroundMs }
        val rows = days.groupBy { it.dayEpoch }.map { (day, same) ->
            RetainedDailyTotalEntity(packageName, day, (kept[day] ?: 0) + same.sumOf { it.foregroundMs })
        }
        upsertTotals(rows)
    }

    suspend fun removeDetail(packageName: String) {
        deleteSessions(packageName)
        deleteAppRuleResults(packageName)
        deleteAppAchievements(packageName)
        pauseCombinedUsingApp(packageName)
        deleteAppRules(packageName)
        deleteApp(packageName)
    }

    @Query(
        "SELECT day_epoch, SUM(end_ms - start_ms) AS foreground_ms FROM usage_sessions " +
            "WHERE package_name = :packageName AND device_id IS NULL GROUP BY day_epoch",
    )
    suspend fun sessionDays(packageName: String): List<AppDayRow>

    @Query("SELECT * FROM retained_daily_totals WHERE package_name = :packageName")
    suspend fun totalsOf(packageName: String): List<RetainedDailyTotalEntity>

    @Upsert
    suspend fun upsertTotals(rows: List<RetainedDailyTotalEntity>)

    @Upsert
    suspend fun upsertPolicy(policy: TrackingPolicyEntity)

    @Query("UPDATE tracking_policies SET counted_until_ms = :until WHERE package_name = :packageName")
    suspend fun setCountedUntil(packageName: String, until: Long)

    @Query("DELETE FROM retained_daily_totals WHERE package_name = :packageName")
    suspend fun deleteTotals(packageName: String)

    @Query("DELETE FROM usage_sessions WHERE package_name = :packageName")
    suspend fun deleteSessions(packageName: String)

    @Query(
        "DELETE FROM rule_results WHERE rule_uid IN " +
            "(SELECT uid FROM usage_rules WHERE target_type = 'APP' AND target_package = :packageName)",
    )
    suspend fun deleteAppRuleResults(packageName: String)

    @Query(
        "DELETE FROM achievements WHERE rule_uid IN " +
            "(SELECT uid FROM usage_rules WHERE target_type = 'APP' AND target_package = :packageName)",
    )
    suspend fun deleteAppAchievements(packageName: String)

    /** CMB-03: a combined goal that used one of the app's goals as a part is paused, as when the part is deleted. */
    @Query(
        "UPDATE usage_rules SET enabled = 0 WHERE uid IN (SELECT combined_uid FROM rule_parts WHERE part_uid IN " +
            "(SELECT uid FROM usage_rules WHERE target_type = 'APP' AND target_package = :packageName))",
    )
    suspend fun pauseCombinedUsingApp(packageName: String)

    /** Parts and group memberships cascade; a combined goal left with one part reads as a paused draft (CMB-01). */
    @Query("DELETE FROM usage_rules WHERE target_type = 'APP' AND target_package = :packageName")
    suspend fun deleteAppRules(packageName: String)

    @Query("DELETE FROM apps WHERE package_name = :packageName")
    suspend fun deleteApp(packageName: String)

    @RawQuery
    suspend fun pragma(query: SupportSQLiteQuery): Int

    /**
     * DNT-05: after an erasure, copy the write-ahead log into the database file and truncate it, so the deleted rows
     * do not linger in the log (secure_delete overwrites them in the file). Returns 1 when a reader kept it busy.
     */
    suspend fun checkpointLog(): Int = pragma(SimpleSQLiteQuery("PRAGMA wal_checkpoint(TRUNCATE)"))

    companion object {
        const val DAILY_TOTALS = "DAILY_TOTALS"
        const val EXCLUDE = "EXCLUDE"
        const val TRACKED = "TRACKED"
    }
}
