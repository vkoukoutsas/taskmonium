package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Schema v13 (DNT-01): how an app is tracked when it is not tracked normally. The row stays after Track again (mode
 * TRACKED) so that no refresh or import brings back detail from before [effectiveMs] (ADR-0014). No label is kept:
 * the app's stored metadata is deleted; screens read the label from the phone or show the package.
 */
@Entity(tableName = "tracking_policies")
data class TrackingPolicyEntity(
    @PrimaryKey @ColumnInfo(name = "package_name") val packageName: String,
    /** DAILY_TOTALS | EXCLUDE | TRACKED. */
    val mode: String,
    /** When the current mode was confirmed. TRACKED: sessions start no earlier than this. */
    @ColumnInfo(name = "effective_ms") val effectiveMs: Long,
    /** DAILY_TOTALS: foreground time up to here is already in [RetainedDailyTotalEntity]; later time is added once. */
    @ColumnInfo(name = "counted_until_ms") val countedUntilMs: Long,
)

/** Schema v13 (DNT-01): an app's foreground time on one local day, kept without any session detail. */
@Entity(
    tableName = "retained_daily_totals",
    primaryKeys = ["package_name", "day_epoch"],
    indices = [Index(value = ["day_epoch"], name = "index_retained_daily_totals_day")],
)
data class RetainedDailyTotalEntity(
    @ColumnInfo(name = "package_name") val packageName: String,
    @ColumnInfo(name = "day_epoch") val dayEpoch: Long,
    @ColumnInfo(name = "foreground_ms") val foregroundMs: Long,
)
