package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * FIT-03: one hour of a metric aggregated by Health Connect (steps now). Long layout: a new metric is a new `metric`
 * key, not a new column. Keyed by the UTC instant of the hour, so periods are summed in the viewing zone (RANGE-11).
 * No row = Health Connect had no data for the hour.
 */
@Entity(tableName = "fitness_hourly", primaryKeys = ["metric", "start_ms"])
data class FitnessHourEntity(
    val metric: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    val value: Double,
    @ColumnInfo(name = "synced_at_ms") val syncedAtMs: Long,
)

/** FIT-05: a walk, hike or ride from Health Connect. Never deleted by a sync. */
@Entity(tableName = "activity_sessions", indices = [Index("start_ms")])
data class ActivitySessionEntity(
    /** Health Connect record id. */
    @PrimaryKey @ColumnInfo(name = "hc_id") val hcId: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    @ColumnInfo(name = "zone_offset_s") val zoneOffsetSeconds: Int?,
    /** Raw Health Connect exercise type, kept so the mapping to [activity] can change without a re-import. */
    @ColumnInfo(name = "hc_type") val hcType: Int,
    /** ActivityType key: walking, hiking, biking, biking_stationary. */
    val activity: String,
    val title: String?,
    @ColumnInfo(name = "source_package") val sourcePackage: String,
    @ColumnInfo(name = "recording_method") val recordingMethod: Int?,
    @ColumnInfo(name = "active_ms") val activeMs: Long,
    @ColumnInfo(name = "last_modified_ms") val lastModifiedMs: Long,
    @ColumnInfo(name = "synced_at_ms") val syncedAtMs: Long,
)

/** Per-session values in the same long layout: steps now; distance or heart rate later. */
@Entity(
    tableName = "activity_session_values",
    primaryKeys = ["session_id", "metric"],
    foreignKeys = [
        ForeignKey(
            entity = ActivitySessionEntity::class,
            parentColumns = ["hc_id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ActivitySessionValueEntity(
    @ColumnInfo(name = "session_id") val sessionId: String,
    val metric: String,
    val value: Double,
)
