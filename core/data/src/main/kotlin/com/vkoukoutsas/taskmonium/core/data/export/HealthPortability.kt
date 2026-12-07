package com.vkoukoutsas.taskmonium.core.data.export

import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepSessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepStageEntity
import com.vkoukoutsas.taskmonium.core.database.model.ImportBatch
import com.vkoukoutsas.taskmonium.core.portability.HealthRecordExportRow
import com.vkoukoutsas.taskmonium.core.portability.HealthTables
import com.vkoukoutsas.taskmonium.core.portability.HealthValueRow
import com.vkoukoutsas.taskmonium.core.portability.SleepSessionExportRow
import com.vkoukoutsas.taskmonium.core.portability.SleepStageRow

/** HCD-16 (A-HCD-16): stored health records and sleep as export rows. */
internal fun healthTables(
    records: List<HealthRecordEntity>,
    values: List<HealthRecordValueEntity>,
    sleep: List<SleepSessionEntity>,
    stages: List<SleepStageEntity>,
) = HealthTables(
    records = records.map {
        HealthRecordExportRow(
            it.hcId, it.recordType, it.startMs, it.endMs, it.startZoneOffsetSeconds, it.endZoneOffsetSeconds,
            it.sourcePackage, it.recordingMethod, it.deviceType, it.title, it.notes, it.payload, it.lastModifiedMs,
            it.deletedInHcMs,
        )
    },
    values = values.map { HealthValueRow(it.recordId, it.field, it.numValue, it.textValue) },
    sleep = sleep.map {
        SleepSessionExportRow(
            it.hcId, it.startMs, it.endMs, it.startZoneOffsetSeconds, it.endZoneOffsetSeconds, it.title, it.notes,
            it.sourcePackage, it.recordingMethod, it.deviceType, it.lastModifiedMs, it.deletedInHcMs,
        )
    },
    stages = stages.map { SleepStageRow(it.sessionId, it.startMs, it.endMs, it.stage) },
)

/** HCD-16 (A-HCD-16): like fitness (FIT-16), only from this phone's own archive; [syncedAtMs] marks them restored. */
internal fun ImportBatch.withHealth(tables: HealthTables, fromThisPhone: Boolean, syncedAtMs: Long): ImportBatch {
    if (!fromThisPhone || tables.isEmpty) return this
    return copy(
        healthRecords = tables.records.map {
            HealthRecordEntity(
                hcId = it.hcId,
                recordType = it.recordType,
                startMs = it.startMs,
                endMs = it.endMs,
                startZoneOffsetSeconds = it.startZoneOffsetSeconds,
                endZoneOffsetSeconds = it.endZoneOffsetSeconds,
                sourcePackage = it.sourcePackage,
                recordingMethod = it.recordingMethod,
                deviceType = it.deviceType,
                title = it.title,
                notes = it.notes,
                payload = it.payload,
                lastModifiedMs = it.lastModifiedMs,
                syncedAtMs = syncedAtMs,
                deletedInHcMs = it.deletedInHcMs,
            )
        },
        healthValues = tables.values.map { HealthRecordValueEntity(it.hcId, it.field, it.numValue, it.textValue) },
        sleepSessions = tables.sleep.map {
            SleepSessionEntity(
                hcId = it.hcId,
                startMs = it.startMs,
                endMs = it.endMs,
                startZoneOffsetSeconds = it.startZoneOffsetSeconds,
                endZoneOffsetSeconds = it.endZoneOffsetSeconds,
                title = it.title,
                notes = it.notes,
                sourcePackage = it.sourcePackage,
                recordingMethod = it.recordingMethod,
                deviceType = it.deviceType,
                lastModifiedMs = it.lastModifiedMs,
                syncedAtMs = syncedAtMs,
                deletedInHcMs = it.deletedInHcMs,
            )
        },
        sleepStages = tables.stages.map { SleepStageEntity(it.hcId, it.startMs, it.endMs, it.stage) },
    )
}
