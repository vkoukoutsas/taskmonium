package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * HCD-09 (H4): a cycle-tracking or sexual-activity record from Health Connect, in the separate database
 * `health_sensitive.db` (kept out of Android backup and device transfer). Same shape as [HealthRecordEntity]: the
 * fields are in [SensitiveRecordValueEntity]. Never deleted by a sync: a record deleted in Health Connect gets
 * [deletedInHcMs] and is hidden (H5, HCD-13).
 */
@Entity(tableName = "sensitive_records", indices = [Index(value = ["record_type", "start_ms"])])
data class SensitiveRecordEntity(
    @PrimaryKey @ColumnInfo(name = "hc_id") val hcId: String,
    /** `HealthDataType.key`, e.g. `menstruation_flow`. */
    @ColumnInfo(name = "record_type") val recordType: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
    @ColumnInfo(name = "end_ms") val endMs: Long,
    @ColumnInfo(name = "start_zone_offset_s") val startZoneOffsetSeconds: Int?,
    @ColumnInfo(name = "end_zone_offset_s") val endZoneOffsetSeconds: Int?,
    @ColumnInfo(name = "source_package") val sourcePackage: String,
    @ColumnInfo(name = "recording_method") val recordingMethod: Int?,
    @ColumnInfo(name = "device_type") val deviceType: Int?,
    @ColumnInfo(name = "last_modified_ms") val lastModifiedMs: Long,
    @ColumnInfo(name = "synced_at_ms") val syncedAtMs: Long,
    @ColumnInfo(name = "deleted_in_hc_ms") val deletedInHcMs: Long? = null,
)

/** One field of a [SensitiveRecordEntity]: Health Connect's enum int as a number (flow, result, protection used…). */
@Entity(
    tableName = "sensitive_record_values",
    primaryKeys = ["record_id", "field"],
    foreignKeys = [
        ForeignKey(
            entity = SensitiveRecordEntity::class,
            parentColumns = ["hc_id"],
            childColumns = ["record_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SensitiveRecordValueEntity(
    @ColumnInfo(name = "record_id") val recordId: String,
    val field: String,
    @ColumnInfo(name = "num_value") val numValue: Double? = null,
    @ColumnInfo(name = "text_value") val textValue: String? = null,
)
