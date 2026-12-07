package com.vkoukoutsas.taskmonium.core.data.export

import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HiddenActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.ImportBatch
import com.vkoukoutsas.taskmonium.core.portability.ActivitySessionExportRow
import com.vkoukoutsas.taskmonium.core.portability.ActivityValueRow
import com.vkoukoutsas.taskmonium.core.portability.FitnessHourRow
import com.vkoukoutsas.taskmonium.core.portability.FitnessTables

/**
 * FIT-16 (A-FIT-16): the stored fitness rows as export rows; a hidden session carries when it was hidden.
 * REV-15: sessions deleted in Health Connect (`deletedInHcMs != null`) and their values are excluded.
 */
internal fun fitnessTables(
    hours: List<FitnessHourEntity>,
    sessions: List<ActivitySessionEntity>,
    values: List<ActivitySessionValueEntity>,
    hidden: List<HiddenActivitySessionEntity>,
): FitnessTables {
    val activeSessions = sessions.filter { it.deletedInHcMs == null }
    val activeIds = activeSessions.mapTo(HashSet()) { it.hcId }
    val hiddenAt = hidden.associate { it.hcId to it.hiddenAtMs }
    return FitnessTables(
        hours = hours.map { FitnessHourRow(it.metric, it.startMs, it.value) },
        sessions = activeSessions.map { it.toRow(hiddenAt[it.hcId]) },
        values = values.filter { it.sessionId in activeIds }
            .map { ActivityValueRow(it.sessionId, it.metric, it.value) },
    )
}

private fun ActivitySessionEntity.toRow(hiddenAtMs: Long?) = ActivitySessionExportRow(
    hcId = hcId,
    startMs = startMs,
    endMs = endMs,
    zoneOffsetSeconds = zoneOffsetSeconds,
    endZoneOffsetSeconds = endZoneOffsetSeconds,
    hcType = hcType,
    activity = activity,
    title = title,
    sourcePackage = sourcePackage,
    recordingMethod = recordingMethod,
    activeMs = activeMs,
    lastModifiedMs = lastModifiedMs,
    notes = notes,
    deviceType = deviceType,
    hasRoute = hasRoute,
    plannedSessionId = plannedSessionId,
    deletedInHcMs = deletedInHcMs,
    hiddenAtMs = hiddenAtMs,
)

/**
 * FIT-16 (A-FIT-16): fitness rows to add to [batch]. Only from this phone's own archive: the tables have no device, so
 * another phone's steps would add up with this phone's. [syncedAtMs] marks them as restored now.
 */
internal fun ImportBatch.withFitness(tables: FitnessTables, fromThisPhone: Boolean, syncedAtMs: Long): ImportBatch {
    if (!fromThisPhone || tables.isEmpty) return this
    return copy(
        fitnessHours = tables.hours.map { FitnessHourEntity(it.metric, it.startMs, it.value, syncedAtMs) },
        activitySessions = tables.sessions.map { it.toEntity(syncedAtMs) },
        activityValues = tables.values.map { ActivitySessionValueEntity(it.hcId, it.metric, it.value) },
        hiddenActivities = tables.sessions.mapNotNull { row ->
            row.hiddenAtMs?.let { HiddenActivitySessionEntity(row.hcId, it) }
        },
    )
}

private fun ActivitySessionExportRow.toEntity(syncedAtMs: Long) = ActivitySessionEntity(
    hcId = hcId,
    startMs = startMs,
    endMs = endMs,
    zoneOffsetSeconds = zoneOffsetSeconds,
    hcType = hcType,
    activity = activity,
    title = title,
    sourcePackage = sourcePackage,
    recordingMethod = recordingMethod,
    activeMs = activeMs,
    lastModifiedMs = lastModifiedMs,
    syncedAtMs = syncedAtMs,
    endZoneOffsetSeconds = endZoneOffsetSeconds,
    notes = notes,
    deviceType = deviceType,
    hasRoute = hasRoute,
    plannedSessionId = plannedSessionId,
    deletedInHcMs = deletedInHcMs,
)
