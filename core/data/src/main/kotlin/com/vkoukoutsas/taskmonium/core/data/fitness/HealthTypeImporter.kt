package com.vkoukoutsas.taskmonium.core.data.fitness

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.database.dao.FitnessDao
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRead
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthSession
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.TrackedFitnessData
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

/**
 * HCD-03: reads one [HealthDataType] from Health Connect and stores it. [HealthConnectSync] runs every importer it is
 * given (a Hilt set) in [HealthDataType.priority] order for the catch-up and the history import; adding a type is
 * adding an importer.
 */
interface HealthTypeImporter {
    val type: HealthDataType

    /** Start (or, for sessions, end) of the newest stored data of [type]; null when none is stored. */
    suspend fun latestStoredMillis(): Long?

    /** Reads `[from, to)` and upserts it. The number of rows written, or why nothing was. Never deletes. */
    suspend fun write(from: Long, to: Long, zone: ZoneId): HealthRead<Int>
}

/** Hourly step totals (aggregate API: no overlap between phone and watch), read in [CHUNK_DAYS]-day slices. */
class StepsImporter @Inject constructor(
    private val source: HealthDataSource,
    private val dao: FitnessDao,
    private val timeSource: TimeSource,
) : HealthTypeImporter {
    override val type = HealthDataType.STEPS

    override suspend fun latestStoredMillis(): Long? = dao.latestHourStart(FitnessMetric.STEPS.key)

    override suspend fun write(from: Long, to: Long, zone: ZoneId): HealthRead<Int> {
        var written = 0
        var chunkFrom = from
        while (chunkFrom < to) {
            val chunkTo = minOf(to, nextChunk(chunkFrom, zone))
            when (val read = source.hourlySteps(chunkFrom, chunkTo)) {
                is HealthRead.Ok -> {
                    val syncedAt = timeSource.nowMillis()
                    dao.upsertHours(
                        read.value.map { FitnessHourEntity(it.metric.key, it.startMillis, it.value, syncedAt) },
                    )
                    written += read.value.size
                }

                else -> return read.failure()
            }
            chunkFrom = chunkTo
        }
        return HealthRead.Ok(written)
    }

    private fun nextChunk(from: Long, zone: ZoneId): Long = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
        .plusDays(CHUNK_DAYS).atStartOfDay(zone).toInstant().toEpochMilli()

    private companion object {
        /** 168 hourly buckets per steps request. */
        const val CHUNK_DAYS = 7L
    }
}

/** Tracked exercise sessions with the steps their own app recorded, a batch per transaction. */
class ExerciseImporter @Inject constructor(
    private val source: HealthDataSource,
    private val dao: FitnessDao,
    private val timeSource: TimeSource,
) : HealthTypeImporter {
    override val type = HealthDataType.EXERCISE

    override suspend fun latestStoredMillis(): Long? = dao.latestSessionEnd()

    @Suppress("ReturnCount") // a failed read stops before anything is written
    override suspend fun write(from: Long, to: Long, zone: ZoneId): HealthRead<Int> {
        val read = when (val sessions = source.sessions(from, to, TrackedFitnessData.activities)) {
            is HealthRead.Ok -> sessions.value
            else -> return sessions.failure()
        }
        if (read.isEmpty()) return HealthRead.Ok(0)
        val values = mutableListOf<ActivitySessionValueEntity>()
        for (session in read) {
            when (val steps = source.stepsDuring(session)) {
                is HealthRead.Ok -> steps.value?.let {
                    values += ActivitySessionValueEntity(session.id, FitnessMetric.STEPS.key, it.toDouble())
                }

                else -> return steps.failure()
            }
        }
        val syncedAt = timeSource.nowMillis()
        dao.upsertSessionsWithValues(read.map { it.toEntity(syncedAt) }, values)
        return HealthRead.Ok(read.size)
    }

    private fun HealthSession.toEntity(syncedAt: Long) = ActivitySessionEntity(
        hcId = id,
        startMs = startMillis,
        endMs = endMillis,
        zoneOffsetSeconds = zoneOffsetSeconds,
        hcType = hcType,
        activity = type.key,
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
    )
}

/** A failed read as a read of another type (a failure carries no value). */
internal fun <T> HealthRead<*>.failure(): HealthRead<T> = when (this) {
    is HealthRead.Ok -> error("Not a failure: $this")
    HealthRead.NoPermission -> HealthRead.NoPermission
    HealthRead.RateLimited -> HealthRead.RateLimited
    HealthRead.Unavailable -> HealthRead.Unavailable
    is HealthRead.Failed -> this
}
