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

/**
 * FIT-05: an exercise session from Health Connect (walks, hikes and rides now; every type later, HCD-07). Never deleted
 * by a sync. Schema v7 (HCD-01) added the end offset, notes, device, route flag, planned session and deletion mark.
 */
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
    @ColumnInfo(name = "end_zone_offset_s") val endZoneOffsetSeconds: Int? = null,
    val notes: String? = null,
    /** Health Connect's Device.TYPE_* of the recording device; null when unknown. */
    @ColumnInfo(name = "device_type") val deviceType: Int? = null,
    /** Health Connect has a route for it (stored in `exercise_route_points` when readable, HCD-10). */
    @ColumnInfo(name = "has_route", defaultValue = "0") val hasRoute: Boolean = false,
    @ColumnInfo(name = "planned_session_id") val plannedSessionId: String? = null,
    /** H5 / HCD-13: deleted in Health Connect; the row is kept and hidden. */
    @ColumnInfo(name = "deleted_in_hc_ms") val deletedInHcMs: Long? = null,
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
