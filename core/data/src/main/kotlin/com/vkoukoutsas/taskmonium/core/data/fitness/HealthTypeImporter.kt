package com.vkoukoutsas.taskmonium.core.data.fitness

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseLapEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseRoutePointEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseSegmentEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepSessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepStageEntity
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRead
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRecordData
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthSession
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthSleep
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthStorage
import com.vkoukoutsas.taskmonium.core.model.HourlyMetrics
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * HCD-03: reads one [HealthDataType] from Health Connect and stores it. [HealthConnectSync] runs every importer it is
 * given (a Hilt set) in [HealthDataType.priority] order for the catch-up and the history import.
 */
interface HealthTypeImporter {
    val type: HealthDataType

    /** Start (or, for sessions and nights, end) of the newest stored data of [type]; null when none is stored. */
    suspend fun latestStoredMillis(): Long?

    /**
     * Reads `[from, to)` and upserts it; [readable] are the types this app may read now (per-session values ask only
     * for those). The number of rows written, or why nothing was. Never deletes.
     */
    suspend fun write(from: Long, to: Long, zone: ZoneId, readable: Set<HealthDataType>): HealthRead<Int>
}

/**
 * HCD-04..10: the importer of any catalog type. It writes:
 *  - the type's hourly metrics ([HourlyMetrics.of]; aggregate API, [CHUNK_DAYS]-day requests), then
 *  - by storage shape: exercise sessions with their values, segments, laps and readable route (HCD-07/10); nights
 *    with stages (HCD-06); records with values (HCD-05; series types too, as summaries, HCD-08); cycle tracking and
 *    sexual activity into `health_sensitive.db` (HCD-09).
 */
class CatalogImporter(
    override val type: HealthDataType,
    private val source: HealthDataSource,
    private val store: HealthStore,
    private val timeSource: TimeSource,
) : HealthTypeImporter {
    private val metrics = HourlyMetrics.of(type)

    /** Whether records are read one by one: every record type, and the series types (summaries, H1). */
    private val readsRecords = type.storage == HealthStorage.RECORD ||
        type.storage == HealthStorage.SENSITIVE ||
        type in HealthDataType.SERIES

    override suspend fun latestStoredMillis(): Long? = when (type.storage) {
        HealthStorage.HOURLY -> store.latestHourStart(metrics.first().key)
        HealthStorage.EXERCISE -> store.latestSessionEnd()
        HealthStorage.SLEEP -> store.latestSleepEnd()
        HealthStorage.RECORD -> store.latestRecordStart(type.key)
        HealthStorage.SENSITIVE -> store.latestSensitiveStart(type.key)
    }

    @Suppress("ReturnCount") // a failed read stops before the next part is read
    override suspend fun write(from: Long, to: Long, zone: ZoneId, readable: Set<HealthDataType>): HealthRead<Int> {
        var written = 0
        if (metrics.isNotEmpty()) {
            when (val hours = writeHours(from, to)) {
                is HealthRead.Ok -> written += hours.value
                else -> return hours
            }
        }
        val rows = when {
            type.storage == HealthStorage.EXERCISE -> writeSessions(from, to, readable)
            type.storage == HealthStorage.SLEEP -> writeSleep(from, to)
            readsRecords -> writeRecords(from, to)
            else -> HealthRead.Ok(0)
        }
        return if (rows is HealthRead.Ok) HealthRead.Ok(written + rows.value) else rows
    }

    @Suppress("ReturnCount") // early exits per guard
    private suspend fun writeHours(from: Long, to: Long): HealthRead<Int> {
        if (to <= from) return HealthRead.Ok(0)
        var written = 0
        var chunkFrom = utcHourStart(from)
        while (chunkFrom < to) {
            val chunkTo = minOf(to, chunkFrom + CHUNK_MILLIS)
            when (val read = source.hourly(type, chunkFrom, chunkTo)) {
                is HealthRead.Ok -> {
                    val syncedAt = timeSource.nowMillis()
                    store.upsertHours(read.value.map { FitnessHourEntity(it.key, it.startMillis, it.value, syncedAt) })
                    written += read.value.size
                }

                else -> return read.failure()
            }
            chunkFrom = chunkTo
        }
        return HealthRead.Ok(written)
    }

    @Suppress("ReturnCount") // empty list, failed session read, or aborting on rate limit/unavailable
    private suspend fun writeSessions(from: Long, to: Long, readable: Set<HealthDataType>): HealthRead<Int> {
        val read = when (val sessions = source.sessions(from, to)) {
            is HealthRead.Ok -> sessions.value
            else -> return sessions.failure()
        }
        if (read.isEmpty()) return HealthRead.Ok(0)
        val syncedAt = timeSource.nowMillis()
        val rows = mutableListOf<ExerciseRows>()
        var failure: HealthRead.Failed? = null
        for (session in read) {
            // Health Connect rejects zero-length TimeRangeFilter.between(t, t) with IllegalArgumentException.
            if (session.endMillis <= session.startMillis) {
                rows += session.toRows(emptyMap(), syncedAt)
                continue
            }
            when (val v = source.sessionValues(session, readable)) {
                is HealthRead.Ok -> rows += session.toRows(v.value, syncedAt)

                is HealthRead.Failed -> failure = failure ?: v

                else -> {
                    if (rows.isNotEmpty()) store.upsertExercise(rows)
                    return v.failure()
                }
            }
        }
        if (rows.isNotEmpty()) store.upsertExercise(rows)
        return failure ?: HealthRead.Ok(rows.size)
    }

    private suspend fun writeSleep(from: Long, to: Long): HealthRead<Int> = when (val read = source.sleep(from, to)) {
        is HealthRead.Ok -> {
            val syncedAt = timeSource.nowMillis()
            store.upsertSleep(read.value.map { it.toEntity(syncedAt) }, read.value.flatMap { it.stageEntities() })
            HealthRead.Ok(read.value.size)
        }

        else -> read.failure()
    }

    private suspend fun writeRecords(from: Long, to: Long): HealthRead<Int> =
        when (val read = source.records(type, from, to)) {
            is HealthRead.Ok -> {
                val syncedAt = timeSource.nowMillis()
                if (type.storage == HealthStorage.SENSITIVE) {
                    store.upsertSensitive(
                        read.value.map { it.toSensitiveEntity(syncedAt) },
                        read.value.flatMap { it.sensitiveValues() },
                    )
                } else {
                    store.upsertRecords(read.value.map { it.toEntity(syncedAt) }, read.value.flatMap { it.values() })
                }
                HealthRead.Ok(read.value.size)
            }

            else -> read.failure()
        }

    private fun utcHourStart(millis: Long): Long =
        Instant.ofEpochMilli(millis).truncatedTo(ChronoUnit.HOURS).toEpochMilli()

    companion object {
        /** 168 hourly buckets per aggregate request. */
        const val CHUNK_DAYS = 7L
        private const val HOURS_PER_DAY = 24L
        private const val HOUR_MS = 3_600_000L
        private const val CHUNK_MILLIS = CHUNK_DAYS * HOURS_PER_DAY * HOUR_MS

        /** One importer per catalog type; the sync runs those whose type may be read. */
        fun all(source: HealthDataSource, store: HealthStore, timeSource: TimeSource): Set<HealthTypeImporter> =
            HealthDataType.entries.mapTo(LinkedHashSet()) { CatalogImporter(it, source, store, timeSource) }
    }
}

internal fun HealthSession.toRows(values: Map<String, Double>, syncedAt: Long) = ExerciseRows(
    session = ActivitySessionEntity(
        hcId = id,
        startMs = startMillis,
        endMs = endMillis,
        zoneOffsetSeconds = zoneOffsetSeconds,
        hcType = hcType,
        activity = activityKey,
        title = title,
        sourcePackage = sourcePackage,
        recordingMethod = recordingMethod,
        activeMs = activeMillis,
        lastModifiedMs = lastModifiedMillis,
        syncedAtMs = syncedAt,
        endZoneOffsetSeconds = endZoneOffsetSeconds,
        notes = notes,
        deviceType = deviceType,
        hasRoute = hasRoute,
        plannedSessionId = plannedSessionId,
    ),
    values = values.map { (key, value) -> ActivitySessionValueEntity(id, key, value) },
    // Two segments of one type can't start at the same instant; laps likewise (primary keys).
    segments = segments.distinctBy { it.startMillis to it.segmentType }
        .map { ExerciseSegmentEntity(id, it.startMillis, it.endMillis, it.segmentType, it.repetitions) },
    laps = laps.distinctBy {
        it.startMillis
    }.map { ExerciseLapEntity(id, it.startMillis, it.endMillis, it.lengthMeters) },
    route = route?.distinctBy { it.timeMillis }?.map {
        ExerciseRoutePointEntity(
            sessionId = id,
            timeMs = it.timeMillis,
            latitude = it.latitude,
            longitude = it.longitude,
            altitudeM = it.altitudeMeters,
            horizontalAccuracyM = it.horizontalAccuracyMeters,
            verticalAccuracyM = it.verticalAccuracyMeters,
        )
    },
)

private fun HealthSleep.toEntity(syncedAt: Long) = SleepSessionEntity(
    hcId = id,
    startMs = startMillis,
    endMs = endMillis,
    startZoneOffsetSeconds = startZoneOffsetSeconds,
    endZoneOffsetSeconds = endZoneOffsetSeconds,
    title = title,
    notes = notes,
    sourcePackage = sourcePackage,
    recordingMethod = recordingMethod,
    deviceType = deviceType,
    lastModifiedMs = lastModifiedMillis,
    syncedAtMs = syncedAt,
)

private fun HealthSleep.stageEntities() = stages.distinctBy { it.startMillis }
    .map { SleepStageEntity(id, it.startMillis, it.endMillis, it.stage) }

private fun HealthRecordData.toEntity(syncedAt: Long) = HealthRecordEntity(
    hcId = id,
    recordType = type.key,
    startMs = startMillis,
    endMs = endMillis,
    startZoneOffsetSeconds = startZoneOffsetSeconds,
    endZoneOffsetSeconds = endZoneOffsetSeconds,
    sourcePackage = sourcePackage,
    recordingMethod = recordingMethod,
    deviceType = deviceType,
    title = title,
    notes = notes,
    payload = payload,
    lastModifiedMs = lastModifiedMillis,
    syncedAtMs = syncedAt,
)

private fun HealthRecordData.values() = numbers.map { (f, v) -> HealthRecordValueEntity(id, f, numValue = v) } +
    texts.map { (f, v) -> HealthRecordValueEntity(id, f, textValue = v) }

private fun HealthRecordData.toSensitiveEntity(syncedAt: Long) = SensitiveRecordEntity(
    hcId = id,
    recordType = type.key,
    startMs = startMillis,
    endMs = endMillis,
    startZoneOffsetSeconds = startZoneOffsetSeconds,
    endZoneOffsetSeconds = endZoneOffsetSeconds,
    sourcePackage = sourcePackage,
    recordingMethod = recordingMethod,
    deviceType = deviceType,
    lastModifiedMs = lastModifiedMillis,
    syncedAtMs = syncedAt,
)

private fun HealthRecordData.sensitiveValues() =
    numbers.map { (f, v) -> SensitiveRecordValueEntity(id, f, numValue = v) } +
        texts.map { (f, v) -> SensitiveRecordValueEntity(id, f, textValue = v) }

/** A failed read as a read of another type (a failure carries no value). */
internal fun <T> HealthRead<*>.failure(): HealthRead<T> = when (this) {
    is HealthRead.Ok -> error("Not a failure: $this")
    HealthRead.NoPermission -> HealthRead.NoPermission
    HealthRead.RateLimited -> HealthRead.RateLimited
    HealthRead.Unavailable -> HealthRead.Unavailable
    is HealthRead.Failed -> this
}
