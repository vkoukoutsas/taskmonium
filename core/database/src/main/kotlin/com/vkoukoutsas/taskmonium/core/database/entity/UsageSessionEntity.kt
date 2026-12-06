package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One foreground session of one app, already split at local midnight, so it belongs to exactly one day.
 * Daily totals are computed with SQL (SUM/COUNT GROUP BY), so there is a single source of truth.
 * Volume: a few hundred rows per day -> ~100k rows/year, trivial for SQLite with the indices below.
 */
@Entity(
    tableName = "usage_sessions",
    indices = [
        Index("day_epoch"),
        Index("package_name", "day_epoch"),
    ],
)
data class UsageSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "package_name") val packageName: String,
    @ColumnInfo(name = "start_ms") val startMillis: Long,
    @ColumnInfo(name = "end_ms") val endMillis: Long,
    /** java.time.LocalDate.toEpochDay() in the zone that was current when the session was recorded. */
    @ColumnInfo(name = "day_epoch") val dayEpoch: Long,
    /**
     * ARCH-03 C: false when a piece of the same app ends exactly where this one starts (a midnight split or an
     * ingestion cutoff), so it is not a new "open". Set by `UsageSessionDao.insertAll`, never by callers.
     */
    @ColumnInfo(name = "is_start", defaultValue = "1") val isStart: Boolean = true,
)
