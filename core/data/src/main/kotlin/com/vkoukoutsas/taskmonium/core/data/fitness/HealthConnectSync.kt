package com.vkoukoutsas.taskmonium.core.data.fitness

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.database.dao.FitnessDao
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthConnectStatus
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRead
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRecordKind
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthSession
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.model.TrackedFitnessData
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The only writer of the fitness tables (FIT-04..07). Reads Health Connect through [HealthDataSource] and upserts:
 * sync never deletes imported data (owner decision 2026-11-30); only the user's [deleteAll] does (PROD-12 B).
 *
 *  - [catchUp]: from the start of the local day of the newest stored data, but never later than the start of
 *    yesterday, up to now. The whole last day is read again, so a walk uploaded later that day is picked up; starting
 *    at yesterday at the latest catches a watch that uploads last evening's data after midnight; a gap of several
 *    days fills in one run.
 *  - [importHistory]: the one-time history import, newest first in [CHUNK_DAYS]-day chunks back to the oldest record
 *    Health Connect returns. The cursor is saved after every chunk, so an interrupted run resumes where it stopped.
 *
 * Both run under one mutex with each other. Reads that fail leave stored data unchanged.
 */
@Singleton
class HealthConnectSync @Inject constructor(
    private val source: HealthDataSource,
    private val status: HealthConnectStatus,
    private val dao: FitnessDao,
    private val syncState: HealthSyncDataSource,
    private val timeSource: TimeSource,
) {
    private val mutex = Mutex()

    /** FIT-07: bring stored data up to now. */
    suspend fun catchUp(): FitnessSyncResult = mutex.withLock {
        val permissions = when (val ready = ready()) {
            is Ready.Yes -> ready.permissions
            is Ready.No -> return ready.result
        }
        val now = timeSource.nowMillis()
        val zone = timeSource.zone()
        val result = write(catchUpStart(now, zone), now, zone, permissions.kinds())
        syncState.recordSync(now, failed = result !is FitnessSyncResult.Success)
        result
    }

    /** Where [catchUp] starts: the newest data's day, at the latest yesterday; yesterday when nothing is stored. */
    internal suspend fun catchUpStart(now: Long, zone: ZoneId): Long {
        val yesterday = localDate(now, zone).minusDays(1)
        val newest = listOfNotNull(dao.latestHourStart(), dao.latestSessionEnd()).maxOrNull()
        val from = newest?.let { minOf(localDate(it, zone), yesterday) } ?: yesterday
        return from.startMillis(zone)
    }

    /**
     * Items in [TrackedFitnessData] that have permission but no imported history yet: what the next [importHistory]
     * reads. Empty = nothing to import.
     */
    suspend fun itemsToImport(): Set<String> {
        val permissions = (ready() as? Ready.Yes)?.permissions ?: return emptySet()
        val state = syncState.current()
        return state.importingItems.ifEmpty { permissions.allowedItems() - state.importedItems }
    }

    /**
     * FIT-06: import history for [itemsToImport], newest first, until the oldest record, a rate limit or a failure.
     * Resumable: each finished chunk moves the saved cursor. Returns [FitnessSyncResult.RateLimited] when Health
     * Connect asked to slow down (call again later).
     */
    suspend fun importHistory(): FitnessSyncResult = mutex.withLock {
        val permissions = when (val ready = ready()) {
            is Ready.Yes -> ready.permissions
            is Ready.No -> return ready.result
        }
        var state = syncState.current()
        if (state.importingItems.isEmpty()) {
            val items = permissions.allowedItems() - state.importedItems
            if (items.isEmpty()) return FitnessSyncResult.Success(0, 0)
            syncState.startImport(items)
            state = syncState.current()
        }
        val items = state.importingItems
        val kinds = items.kinds() intersect permissions.kinds()
        if (kinds.isEmpty()) return FitnessSyncResult.NotConnected
        importChunks(items, kinds, state.importCursorDay, state.importFloorDay, state.emptyChunksInRow)
    }

    /**
     * PROD-12 B: deletes every imported hour and session and marks nothing as imported, so connecting again reads the
     * history again. Under the same mutex as [catchUp] and [importHistory], so no write lands after the delete.
     */
    suspend fun deleteAll() = mutex.withLock {
        dao.deleteAll()
        syncState.resetImport()
    }

    @Suppress("CyclomaticComplexMethod", "ReturnCount") // one loop: chunk, record, stop conditions
    private suspend fun importChunks(
        items: Set<String>,
        kinds: Set<HealthRecordKind>,
        savedCursor: Long?,
        savedFloor: Long?,
        savedEmpty: Long,
    ): FitnessSyncResult {
        val zone = timeSource.zone()
        val now = timeSource.nowMillis()
        val today = localDate(now, zone)
        val floor: LocalDate? = if (savedFloor != null) {
            LocalDate.ofEpochDay(savedFloor)
        } else {
            when (val found = findFloor(kinds)) {
                is HealthRead.Ok -> {
                    val oldest = found.value
                    if (oldest == null) {
                        syncState.finishImport(items) // Health Connect has no data of these kinds
                        return FitnessSyncResult.Success(0, 0)
                    }
                    localDate(oldest, zone).also { syncState.setFloor(it.toEpochDay()) }
                }

                HealthRead.RateLimited -> return rateLimited()

                HealthRead.NoPermission -> return FitnessSyncResult.NotConnected

                HealthRead.Unavailable -> return FitnessSyncResult.Unavailable

                is HealthRead.Failed -> null // unknown: fall back to stopping after empty chunks
            }
        }
        var cursor = savedCursor?.let(LocalDate::ofEpochDay) ?: today.plusDays(1)
        var emptyInRow = savedEmpty
        var hours = 0
        var sessions = 0
        while (true) {
            val stop = floor ?: HARD_FLOOR
            if (!cursor.isAfter(stop) || (floor == null && emptyInRow >= MAX_EMPTY_CHUNKS)) {
                syncState.finishImport(items)
                return FitnessSyncResult.Success(hours, sessions)
            }
            val chunkStart = maxOf(cursor.minusDays(CHUNK_DAYS), stop)
            val from = chunkStart.startMillis(zone)
            val to = minOf(cursor.startMillis(zone), now)
            when (val written = write(from, to, zone, kinds)) {
                is FitnessSyncResult.Success -> {
                    hours += written.hoursWritten
                    sessions += written.sessionsWritten
                    val empty = written.hoursWritten == 0 && written.sessionsWritten == 0
                    emptyInRow = if (empty) emptyInRow + 1 else 0
                    cursor = chunkStart
                    syncState.recordChunk(cursor.toEpochDay(), emptyInRow)
                }

                FitnessSyncResult.RateLimited -> return rateLimited()

                else -> return written
            }
            delay(PAUSE_BETWEEN_CHUNKS_MS)
        }
    }

    private suspend fun rateLimited(): FitnessSyncResult {
        syncState.setRateLimited()
        return FitnessSyncResult.RateLimited
    }

    /** The oldest record over [kinds]; null when there is none. */
    private suspend fun findFloor(kinds: Set<HealthRecordKind>): HealthRead<Long?> {
        val starts = mutableListOf<Long>()
        for (kind in kinds) {
            when (val read = source.oldestRecordMillis(kind)) {
                is HealthRead.Ok -> read.value?.let(starts::add)
                else -> return read
            }
        }
        return HealthRead.Ok(starts.minOrNull())
    }

    /** Reads `[from, to)` for [kinds] and upserts it. Steps are read in chunks so a long gap stays within limits. */
    @Suppress("ReturnCount") // each failed read stops the write at once, before anything later is read
    private suspend fun write(from: Long, to: Long, zone: ZoneId, kinds: Set<HealthRecordKind>): FitnessSyncResult {
        if (to <= from) return FitnessSyncResult.Success(0, 0)
        var hours = 0
        var sessions = 0
        if (HealthRecordKind.STEPS in kinds) {
            var chunkFrom = from
            while (chunkFrom < to) {
                val chunkTo = minOf(to, localDate(chunkFrom, zone).plusDays(CHUNK_DAYS).startMillis(zone))
                when (val read = source.hourlySteps(chunkFrom, chunkTo)) {
                    is HealthRead.Ok -> {
                        val syncedAt = timeSource.nowMillis()
                        dao.upsertHours(
                            read.value.map {
                                FitnessHourEntity(it.metric.key, it.startMillis, it.value, syncedAt)
                            },
                        )
                        hours += read.value.size
                    }

                    else -> return read.toFailure()
                }
                chunkFrom = chunkTo
            }
        }
        if (HealthRecordKind.EXERCISE in kinds) {
            when (val read = source.sessions(from, to, TrackedFitnessData.activities)) {
                is HealthRead.Ok -> sessions = when (val stored = storeSessions(read.value)) {
                    is HealthRead.Ok -> stored.value
                    else -> return stored.toFailure()
                }

                else -> return read.toFailure()
            }
        }
        return FitnessSyncResult.Success(hours, sessions)
    }

    /** Sessions with their steps (from their own app), in one transaction per batch. */
    @Suppress("ReturnCount") // a failed steps read stops before anything is written
    private suspend fun storeSessions(read: List<HealthSession>): HealthRead<Int> {
        if (read.isEmpty()) return HealthRead.Ok(0)
        val syncedAt = timeSource.nowMillis()
        val values = mutableListOf<ActivitySessionValueEntity>()
        for (session in read) {
            when (val steps = source.stepsDuring(session)) {
                is HealthRead.Ok -> steps.value?.let {
                    values += ActivitySessionValueEntity(session.id, FitnessMetric.STEPS.key, it.toDouble())
                }

                else -> return steps.failure()
            }
        }
        dao.upsertSessionsWithValues(read.map { it.toEntity(syncedAt) }, values)
        return HealthRead.Ok(read.size)
    }

    private suspend fun ready(): Ready = when {
        syncState.current().disconnectedAt != null -> Ready.No(FitnessSyncResult.NotConnected)

        status.availability() != HealthAvailability.AVAILABLE -> Ready.No(FitnessSyncResult.Unavailable)

        else -> status.permissions().let { permissions ->
            if (permissions.anyData) Ready.Yes(permissions) else Ready.No(FitnessSyncResult.NotConnected)
        }
    }

    private sealed interface Ready {
        data class Yes(val permissions: HealthPermissionState) : Ready
        data class No(val result: FitnessSyncResult) : Ready
    }

    companion object {
        /** Days per import chunk: 168 hourly buckets per steps request. */
        const val CHUNK_DAYS = 7L

        /** Fallback stop when the oldest record is unknown: about three months without data. */
        const val MAX_EMPTY_CHUNKS = 12L

        /** Short pause between import chunks, to stay under Health Connect's read limits. */
        const val PAUSE_BETWEEN_CHUNKS_MS = 250L

        /** Never import before this day. */
        val HARD_FLOOR: LocalDate = LocalDate.of(2010, 1, 1)

        private const val STEPS_ITEM = "metric:steps"
        private const val ACTIVITY_PREFIX = "activity:"

        /** Items the user's permissions allow reading. */
        fun HealthPermissionState.allowedItems(): Set<String> = TrackedFitnessData.itemKeys.filterTo(HashSet()) {
            (it == STEPS_ITEM && steps) || (it.startsWith(ACTIVITY_PREFIX) && exercise)
        }

        fun HealthPermissionState.kinds(): Set<HealthRecordKind> = buildSet {
            if (steps) add(HealthRecordKind.STEPS)
            if (exercise) add(HealthRecordKind.EXERCISE)
        }

        /** What must be read for [this] items: steps for the step metric, sessions for any activity. */
        fun Set<String>.kinds(): Set<HealthRecordKind> = buildSet {
            if (STEPS_ITEM in this@kinds) add(HealthRecordKind.STEPS)
            if (this@kinds.any { it.startsWith(ACTIVITY_PREFIX) }) add(HealthRecordKind.EXERCISE)
        }

        /** A failed read as a read of another type (a failure carries no value). */
        private fun <T> HealthRead<*>.failure(): HealthRead<T> = when (this) {
            is HealthRead.Ok -> error("Not a failure: $this")
            HealthRead.NoPermission -> HealthRead.NoPermission
            HealthRead.RateLimited -> HealthRead.RateLimited
            HealthRead.Unavailable -> HealthRead.Unavailable
            is HealthRead.Failed -> this
        }

        private fun HealthRead<*>.toFailure(): FitnessSyncResult = when (this) {
            is HealthRead.Ok -> FitnessSyncResult.Success(0, 0)
            HealthRead.NoPermission -> FitnessSyncResult.NotConnected
            HealthRead.RateLimited -> FitnessSyncResult.RateLimited
            HealthRead.Unavailable -> FitnessSyncResult.Unavailable
            is HealthRead.Failed -> FitnessSyncResult.Failed(cause)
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
        )

        private fun LocalDate.startMillis(zone: ZoneId): Long = atStartOfDay(zone).toInstant().toEpochMilli()

        private fun localDate(millis: Long, zone: ZoneId): LocalDate =
            Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    }
}
