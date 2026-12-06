package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * HCD-01 (schema v7, docs/DB_MIGRATION_PLAN.md shape B): one Health Connect record of a type without its own table
 * (weight, blood pressure, a meal…). An instant record has `end_ms = start_ms`. Its fields are in
 * [HealthRecordValueEntity], so a new type needs no migration. Never deleted by a sync: a record deleted in Health
 * Connect gets [deletedInHcMs] and is hidden (H5, HCD-13).
 */
@Entity(tableName = "health_records", indices = [Index(value = ["record_type", "start_ms"])])
data class HealthRecordEntity(
    @PrimaryKey @ColumnInfo(name = "hc_id") val hcId: String,
    /** `HealthDataType.key`, e.g. `weight`. */
    @ColumnInfo(name = "record_type") val recordType: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    @ColumnInfo(name = "start_zone_offset_s") val startZoneOffsetSeconds: Int?,
    @ColumnInfo(name = "end_zone_offset_s") val endZoneOffsetSeconds: Int?,
    @ColumnInfo(name = "source_package") val sourcePackage: String,
    @ColumnInfo(name = "recording_method") val recordingMethod: Int?,
    @ColumnInfo(name = "device_type") val deviceType: Int?,
    val title: String? = null,
    val notes: String? = null,
    /** JSON, only for nested data (planned exercise blocks). */
    val payload: String? = null,
    @ColumnInfo(name = "last_modified_ms") val lastModifiedMs: Long,
    @ColumnInfo(name = "synced_at_ms") val syncedAtMs: Long,
    @ColumnInfo(name = "deleted_in_hc_ms") val deletedInHcMs: Long? = null,
)

/** One field of a [HealthRecordEntity]: a number (units fixed per field, enums as their Health Connect int) or text. */
@Entity(
    tableName = "health_record_values",
    primaryKeys = ["record_id", "field"],
    foreignKeys = [
        ForeignKey(
            entity = HealthRecordEntity::class,
            parentColumns = ["hc_id"],
            childColumns = ["record_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class HealthRecordValueEntity(
    @ColumnInfo(name = "record_id") val recordId: String,
    val field: String,
    @ColumnInfo(name = "num_value") val numValue: Double? = null,
    @ColumnInfo(name = "text_value") val textValue: String? = null,
)

/** HCD-01 / HCD-06 (shape E): a night (or nap) from Health Connect. A night belongs to the local day it ends. */
@Entity(tableName = "sleep_sessions", indices = [Index("end_ms")])
data class SleepSessionEntity(
    @PrimaryKey @ColumnInfo(name = "hc_id") val hcId: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    @ColumnInfo(name = "start_zone_offset_s") val startZoneOffsetSeconds: Int?,
    @ColumnInfo(name = "end_zone_offset_s") val endZoneOffsetSeconds: Int?,
    val title: String?,
    val notes: String?,
    @ColumnInfo(name = "source_package") val sourcePackage: String,
    @ColumnInfo(name = "recording_method") val recordingMethod: Int?,
    @ColumnInfo(name = "device_type") val deviceType: Int?,
    @ColumnInfo(name = "last_modified_ms") val lastModifiedMs: Long,
    @ColumnInfo(name = "synced_at_ms") val syncedAtMs: Long,
    @ColumnInfo(name = "deleted_in_hc_ms") val deletedInHcMs: Long? = null,
)

/** A stage of a [SleepSessionEntity] as recorded; [stage] is Health Connect's STAGE_TYPE_* int. */
@Entity(
    tableName = "sleep_stages",
    primaryKeys = ["session_id", "start_ms"],
    foreignKeys = [
        ForeignKey(
            entity = SleepSessionEntity::class,
            parentColumns = ["hc_id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SleepStageEntity(
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    val stage: Int,
)

/** HCD-07 (shape D): a segment of an exercise session (a set, a pause, …); [segmentType] is Health Connect's int. */
@Entity(
    tableName = "exercise_segments",
    primaryKeys = ["session_id", "start_ms", "segment_type"],
    foreignKeys = [
        ForeignKey(
            entity = ActivitySessionEntity::class,
            parentColumns = ["hc_id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ExerciseSegmentEntity(
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    @ColumnInfo(name = "segment_type") val segmentType: Int,
    val repetitions: Int,
)

/** HCD-07: a lap of an exercise session. */
@Entity(
    tableName = "exercise_laps",
    primaryKeys = ["session_id", "start_ms"],
    foreignKeys = [
        ForeignKey(
            entity = ActivitySessionEntity::class,
            parentColumns = ["hc_id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ExerciseLapEntity(
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    @ColumnInfo(name = "length_m") val lengthM: Double?,
)

/** HCD-10 (H2: stored when available): one GPS point of an exercise session's route. */
@Entity(
    tableName = "exercise_route_points",
    primaryKeys = ["session_id", "time_ms"],
    foreignKeys = [
        ForeignKey(
            entity = ActivitySessionEntity::class,
            parentColumns = ["hc_id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ExerciseRoutePointEntity(
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "time_ms") val timeMs: Long,
    val latitude: Double,
    val longitude: Double,
    @ColumnInfo(name = "altitude_m") val altitudeM: Double?,
    @ColumnInfo(name = "horizontal_accuracy_m") val horizontalAccuracyM: Double?,
    @ColumnInfo(name = "vertical_accuracy_m") val verticalAccuracyM: Double?,
)
