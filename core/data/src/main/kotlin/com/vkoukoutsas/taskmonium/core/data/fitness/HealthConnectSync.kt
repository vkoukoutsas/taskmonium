package com.vkoukoutsas.taskmonium.core.data.fitness

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthConnectStatus
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthRead
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.model.HealthStorage
import com.vkoukoutsas.taskmonium.core.model.HourlyMetrics
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The only writer of the Health Connect tables (FIT-04..07, HCD-03). Each type is read by its [HealthTypeImporter];
 * sync only upserts. Sync never deletes imported data (owner decision 2026-11-30); only the user's [deleteAll] does
 * (PROD-12 B).
 *
 *  - [catchUp]: for each readable type, from the start of the local day of its newest stored data, but never later
 *    than the start of yesterday, up to now. The whole last day is read again, so a walk uploaded later that day is
 *    picked up; starting at yesterday at the latest catches a watch that uploads last evening's data after midnight.
 *    The Changes API moves a type's start further back when an older record was added or edited (by at most
 *    [MAX_CHANGE_LOOKBACK_DAYS]).
 *  - [importHistory]: the one-time history import, one type after another in priority order, each newest first in
 *    [CHUNK_DAYS]-day chunks back to its oldest record. Each type's cursor is saved after every chunk, so an
 *    interrupted run resumes where it stopped; a run reads at most a budget of chunks and then pauses.
 *
 * Both run under one mutex with each other. Reads that fail leave stored data unchanged.
 */
@Singleton
@Suppress("TooManyFunctions") // one step per sync phase
class HealthConnectSync @Inject constructor(
    private val source: HealthDataSource,
    private val status: HealthConnectStatus,
    private val store: HealthStore,
    private val syncState: HealthSyncDataSource,
    private val timeSource: TimeSource,
    importers: Set<@JvmSuppressWildcards HealthTypeImporter>,
) {
    private val mutex = Mutex()
    private val importers: List<HealthTypeImporter> = importers.sortedBy { it.type.priority }

    /** REV-08: runs [block] while no Health Connect sync runs, so export and import see a consistent store. */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /** FIT-07 / HCD-03: bring every readable type up to now. */
    suspend fun catchUp(): FitnessSyncResult = mutex.withLock {
        val permissions = when (val ready = ready()) {
            is Ready.Yes -> ready.permissions
            is Ready.No -> return ready.result
        }
        syncState.reconcileCapabilities(history = permissions.history, routes = permissions.routes)
        val active = importers.filter { it.type in permissions.readable }
        if (active.isEmpty()) return FitnessSyncResult.NotConnected
        val now = timeSource.nowMillis()
        val zone = timeSource.zone()
        val types = active.mapTo(LinkedHashSet()) { it.type }
        val changes = readChanges(types)
        // SYNC-01: with a trusted token only the types Health Connect reports as changed are read, and everything once
        // a day (after DAILY_REREAD_HOUR), so a late upload the token missed still arrives.
        val fullRead = !changes.reliable || dailyReadDue(syncState.current().lastFullReadAt, now, zone)
        val toRead = if (fullRead) active else active.filter { changes.changedAt(it.type, now) != null }
        val totals = Totals()
        val result = readRanges(toRead, changes, permissions.readable, totals, now)
        if (result == null) {
            // HCD-13 (H5): records deleted in Health Connect are marked and hidden, never removed.
            store.markDeleted(changes.deletedIds, now)
            // The token moves on only when every type was stored, so a failed run sees the same changes again.
            changes.nextToken?.let { syncState.setChangesToken(it, types.keys()) }
        }
        val final = result ?: totals.success()
        syncState.recordSync(now, failed = final !is FitnessSyncResult.Success, fullRead = fullRead)
        final
    }

    /** Writes each type from its catch-up start to now; the first failure, or null when every type was stored. */
    private suspend fun readRanges(
        importers: List<HealthTypeImporter>,
        changes: Changes,
        readable: Set<HealthDataType>,
        totals: Totals,
        now: Long,
    ): FitnessSyncResult? {
        val zone = timeSource.zone()
        var result: FitnessSyncResult? = null
        for (importer in importers) {
            val from = catchUpStart(importer.latestStoredMillis(), now, zone, changes.changedAt(importer.type, now))
            when (val written = importer.writeRange(from, now, zone, readable)) {
                is HealthRead.Ok -> totals.add(importer.type, written.value)

                // One type Health Connect rejects must not hold back the others; the run still counts as failed.
                is HealthRead.Failed -> result = result ?: written.toFailure()

                else -> return written.toFailure()
            }
        }
        return result
    }

    /**
     * Items that have permission and an importer but no imported history yet: what the next [importHistory] reads.
     * Empty = nothing to import.
     */
    suspend fun itemsToImport(): Set<String> {
        val permissions = (ready() as? Ready.Yes)?.permissions ?: return emptySet()
        val allowed = allowedItems(permissions)
        val state = syncState.current()
        val reopened = when {
            permissions.history && state.historyGranted == false -> allowed
            permissions.routes && state.routesGranted == false -> HealthDataType.EXERCISE.itemKeys intersect allowed
            else -> emptySet()
        }
        val effectiveImported = state.importedItems - reopened
        val pendingImporting = (state.importingItems intersect allowed) - reopened
        return pendingImporting.ifEmpty { allowed - effectiveImported }
    }

    /**
     * FIT-06 / HCD-03: import history for [itemsToImport], type by type in priority order, newest first, until each
     * type's oldest record. Stops at a rate limit ([FitnessSyncResult.RateLimited]) or a failure, and after
     * [maxChunks] chunks ([FitnessSyncResult.Paused]); a later call resumes at the saved cursors. A type whose
     * permission is gone stays pending.
     */
    @Suppress("ReturnCount") // not ready, nothing to import, and each type's stop
    suspend fun importHistory(maxChunks: Int = MAX_CHUNKS_PER_RUN): FitnessSyncResult = mutex.withLock {
        val permissions = when (val ready = ready()) {
            is Ready.Yes -> ready.permissions
            is Ready.No -> return ready.result
        }
        syncState.reconcileCapabilities(history = permissions.history, routes = permissions.routes)
        val allowed = allowedItems(permissions)
        val state = syncState.current()
        syncState.adoptLegacyProgress(typesOf(state.importingItems).keys())
        var importing = state.importingItems intersect allowed
        if (importing.isEmpty()) {
            importing = allowed - state.importedItems
            if (importing.isEmpty()) {
                // What is left lost its permission: the run ends; those types keep their progress for later.
                if (state.importingItems.isNotEmpty()) syncState.finishImport()
                return FitnessSyncResult.Success(0, 0)
            }
            syncState.startImport(importing)
        }
        val totals = Totals()
        var budget = maxChunks
        var failed: FitnessSyncResult? = null
        for (importer in importers.filter { it.type in typesOf(importing) }) {
            when (val run = importType(importer, budget, permissions.readable)) {
                is TypeRun.Done -> {
                    totals.add(importer.type, run.written)
                    budget -= run.chunks
                    syncState.finishType(importer.type.key, importer.type.itemKeys intersect importing)
                }

                TypeRun.Paused -> return FitnessSyncResult.Paused

                // A type Health Connect rejects stays pending at its cursor; the next types are still imported.
                is TypeRun.Stopped -> if (run.result is FitnessSyncResult.Failed) {
                    failed = failed ?: run.result
                } else {
                    return run.result
                }
            }
        }
        if (failed != null) return failed
        syncState.finishImport()
        totals.success()
    }

    /**
     * Settings → Re-import history: marks everything as not imported under the same mutex as [catchUp],
     * [importHistory] and [deleteAll], so an in-flight import cannot overwrite the reset.
     */
    suspend fun resetImport() = mutex.withLock {
        syncState.resetImport()
    }

    /**
     * PROD-12 B: deletes everything imported from Health Connect and marks nothing as imported, so connecting again
     * reads the history again. Under the same mutex as [catchUp] and [importHistory], so no write lands after it.
     */
    suspend fun deleteAll() = mutex.withLock {
        store.deleteAll()
        syncState.resetImport()
    }

    /** One type's import from its saved cursor; at most [budget] chunks. */
    @Suppress("CyclomaticComplexMethod", "ReturnCount", "LongMethod") // one loop: chunk, record, stop conditions
    private suspend fun importType(
        importer: HealthTypeImporter,
        budget: Int,
        readable: Set<HealthDataType>,
    ): TypeRun {
        val key = importer.type.key
        val zone = timeSource.zone()
        val now = timeSource.nowMillis()
        val progress = syncState.typeProgress(key)
        val savedFloor = progress.floorDay
        val floor: LocalDate? = if (savedFloor != null) {
            LocalDate.ofEpochDay(savedFloor)
        } else {
            when (val found = source.oldestRecordMillis(importer.type)) {
                is HealthRead.Ok -> {
                    val oldest = found.value ?: return TypeRun.Done(0, 0) // Health Connect has none of this type
                    localDate(oldest, zone).also { syncState.setTypeFloor(key, it.toEpochDay()) }
                }

                HealthRead.RateLimited -> return TypeRun.Stopped(rateLimited())

                HealthRead.NoPermission -> return TypeRun.Stopped(FitnessSyncResult.NotConnected)

                HealthRead.Unavailable -> return TypeRun.Stopped(FitnessSyncResult.Unavailable)

                is HealthRead.Failed -> null // unknown: fall back to stopping after empty chunks
            }
        }
        var cursor = progress.cursorDay?.let(LocalDate::ofEpochDay) ?: localDate(now, zone).plusDays(1)
        var emptyInRow = progress.emptyChunksInRow
        var written = 0
        var chunks = 0
        while (true) {
            val stop = floor ?: HARD_FLOOR
            if (!cursor.isAfter(stop) || (floor == null && emptyInRow >= MAX_EMPTY_CHUNKS)) {
                return TypeRun.Done(written, chunks)
            }
            if (chunks >= budget) return TypeRun.Paused
            val chunkStart = maxOf(cursor.minusDays(CHUNK_DAYS), stop)
            val from = chunkStart.startMillis(zone)
            val to = minOf(cursor.startMillis(zone), now)
            when (val read = importer.writeRange(from, to, zone, readable)) {
                is HealthRead.Ok -> {
                    written += read.value
                    emptyInRow = if (read.value == 0) emptyInRow + 1 else 0
                    cursor = chunkStart
                    syncState.recordTypeChunk(key, cursor.toEpochDay(), emptyInRow)
                }

                HealthRead.RateLimited -> return TypeRun.Stopped(rateLimited())

                else -> return TypeRun.Stopped(read.toFailure())
            }
            chunks++
            delay(PAUSE_BETWEEN_CHUNKS_MS)
        }
    }

    /**
     * What changed since the saved token, and the token to save after this run. A missing or expired token gives no
     * changes and a fresh token; a transient failure preserves the saved token; a changed permission set drains the old
     * token first before replacing it.
     */
    private suspend fun readChanges(types: Set<HealthDataType>): Changes {
        val state = syncState.current()
        val saved = state.changesToken ?: return freshChanges(types)
        return when (val read = source.changes(saved)) {
            is HealthRead.Ok -> when {
                read.value.tokenExpired || read.value.nextToken == null -> freshChanges(types)

                state.changesTypes == types.keys() ->
                    Changes(read.value.earliestChange, read.value.deletedIds, read.value.nextToken, reliable = true)

                // Permission set changed: keep the drained changes and issue a token for the new types.
                else -> Changes(
                    read.value.earliestChange,
                    read.value.deletedIds,
                    (source.changesToken(types) as? HealthRead.Ok)?.value,
                )
            }

            // A transient failure must preserve the saved token so pending changes aren't silently skipped.
            HealthRead.RateLimited, is HealthRead.Failed, HealthRead.Unavailable ->
                Changes(emptyMap(), emptySet(), nextToken = null)

            // A revoked type in an old token can cause SecurityException; replace only when types changed.
            HealthRead.NoPermission -> if (state.changesTypes == types.keys()) {
                Changes(emptyMap(), emptySet(), nextToken = null)
            } else {
                freshChanges(types)
            }
        }
    }

    private suspend fun freshChanges(types: Set<HealthDataType>): Changes =
        Changes(emptyMap(), emptySet(), (source.changesToken(types) as? HealthRead.Ok)?.value)

    private suspend fun rateLimited(): FitnessSyncResult {
        syncState.setRateLimited()
        return FitnessSyncResult.RateLimited
    }

    private suspend fun ready(): Ready = when {
        syncState.current().disconnectedAt != null -> Ready.No(FitnessSyncResult.NotConnected)

        status.availability() != HealthAvailability.AVAILABLE -> Ready.No(FitnessSyncResult.Unavailable)

        else -> status.permissions().let { permissions ->
            if (permissions.anyData) Ready.Yes(permissions) else Ready.No(FitnessSyncResult.NotConnected)
        }
    }

    /** Items of the readable types that have an importer. */
    private fun allowedItems(permissions: HealthPermissionState): Set<String> = importers
        .filter { it.type in permissions.readable }
        .flatMapTo(HashSet()) { it.type.itemKeys }

    private sealed interface Ready {
        data class Yes(val permissions: HealthPermissionState) : Ready
        data class No(val result: FitnessSyncResult) : Ready
    }

    private sealed interface TypeRun {
        data class Done(val written: Int, val chunks: Int) : TypeRun
        data object Paused : TypeRun
        data class Stopped(val result: FitnessSyncResult) : TypeRun
    }

    private data class Changes(
        val earliest: Map<HealthDataType, Long>,
        val deletedIds: Set<String>,
        val nextToken: String?,
        /** SYNC-01: read from a saved token for exactly these types, so a type it doesn't name has not changed. */
        val reliable: Boolean = false,
    ) {
        /**
         * Where [type]'s catch-up must reach back to. HCD-13: a deletion names no type and hours have no record id, so
         * after any deletion the hourly metrics are read again for [DELETION_REREAD_DAYS] (an hour emptied entirely
         * keeps its old value: documented limit).
         */
        fun changedAt(type: HealthDataType, now: Long): Long? {
            val changed = earliest[type]
            if (deletedIds.isEmpty() || HourlyMetrics.of(type).isEmpty()) return changed
            val reread = now - Duration.ofDays(DELETION_REREAD_DAYS).toMillis()
            return if (changed == null) reread else minOf(changed, reread)
        }
    }

    /** Rows written per kind of storage, for [FitnessSyncResult.Success]. */
    private class Totals {
        var hours = 0
        var sessions = 0
        var records = 0

        fun add(type: HealthDataType, written: Int) {
            when (type.storage) {
                HealthStorage.HOURLY -> hours += written
                HealthStorage.EXERCISE -> sessions += written
                else -> records += written
            }
        }

        fun success() = FitnessSyncResult.Success(hours, sessions, records)
    }

    companion object {
        /** Days per import chunk. */
        const val CHUNK_DAYS = 7L

        /** Fallback stop when the oldest record is unknown: about three months without data. */
        const val MAX_EMPTY_CHUNKS = 12L

        /** Chunks one [importHistory] run reads before it pauses (about four years of one type). */
        const val MAX_CHUNKS_PER_RUN = 200

        /** How far back a change reported by Health Connect can move a type's catch-up. */
        const val MAX_CHANGE_LOOKBACK_DAYS = 31L

        /** HCD-13: hours read again after a deletion in Health Connect. */
        const val DELETION_REREAD_DAYS = 30L

        /** Short pause between import chunks, to stay under Health Connect's read limits. */
        const val PAUSE_BETWEEN_CHUNKS_MS = 250L

        /** SYNC-01: the first catch-up after this hour reads every type again (late watch uploads). */
        const val DAILY_REREAD_HOUR = 6

        /**
         * SYNC-01: whether the daily full read is due: none yet, or the last one was before the most recent
         * [DAILY_REREAD_HOUR]:00.
         */
        fun dailyReadDue(lastFullReadAt: Long?, now: Long, zone: ZoneId): Boolean {
            if (lastFullReadAt == null) return true
            val nowLocal = java.time.Instant.ofEpochMilli(now).atZone(zone)
            var boundary = nowLocal.toLocalDate().atTime(DAILY_REREAD_HOUR, 0).atZone(zone)
            if (boundary.isAfter(nowLocal)) boundary = boundary.minusDays(1)
            return lastFullReadAt < boundary.toInstant().toEpochMilli()
        }

        /** Never import before this day. */
        val HARD_FLOOR: LocalDate = LocalDate.of(2010, 1, 1)

        /**
         * Where a type's catch-up starts: the day of its newest stored data ([latest]), at the latest yesterday;
         * yesterday when nothing is stored. A change at [changedAt] moves it back to that day, by at most
         * [MAX_CHANGE_LOOKBACK_DAYS].
         */
        fun catchUpStart(latest: Long?, now: Long, zone: ZoneId, changedAt: Long? = null): Long {
            val today = localDate(now, zone)
            val yesterday = today.minusDays(1)
            var from = latest?.let { minOf(localDate(it, zone), yesterday) } ?: yesterday
            if (changedAt != null) {
                from = minOf(from, maxOf(localDate(changedAt, zone), today.minusDays(MAX_CHANGE_LOOKBACK_DAYS)))
            }
            return from.startMillis(zone)
        }

        /** The types [items] belong to. */
        private fun typesOf(items: Set<String>): Set<HealthDataType> =
            items.mapNotNullTo(HashSet(), HealthDataType::ofItem)

        private fun Set<HealthDataType>.keys(): Set<String> = mapTo(HashSet()) { it.key }

        private suspend fun HealthTypeImporter.writeRange(
            from: Long,
            to: Long,
            zone: ZoneId,
            readable: Set<HealthDataType>,
        ): HealthRead<Int> = if (to <= from) HealthRead.Ok(0) else write(from, to, zone, readable)

        private fun HealthRead<*>.toFailure(): FitnessSyncResult = when (this) {
            is HealthRead.Ok -> FitnessSyncResult.Success(0, 0)
            HealthRead.NoPermission -> FitnessSyncResult.NotConnected
            HealthRead.RateLimited -> FitnessSyncResult.RateLimited
            HealthRead.Unavailable -> FitnessSyncResult.Unavailable
            is HealthRead.Failed -> FitnessSyncResult.Failed(cause)
        }

        private fun LocalDate.startMillis(zone: ZoneId): Long = atStartOfDay(zone).toInstant().toEpochMilli()

        private fun localDate(millis: Long, zone: ZoneId): LocalDate =
            Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    }
}
