package com.vkoukoutsas.taskmonium.core.data.ingest

import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.database.dao.PrivacyDao
import com.vkoukoutsas.taskmonium.core.database.dao.UnlockEventDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.TrackingPolicyEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UnlockEventEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.SystemAppCategory
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.usagestats.InstalledAppInfo
import com.vkoukoutsas.taskmonium.core.usagestats.InstalledAppsDataSource
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType
import com.vkoukoutsas.taskmonium.core.usagestats.RawUsageEvent
import com.vkoukoutsas.taskmonium.core.usagestats.UsageAccessChecker
import com.vkoukoutsas.taskmonium.core.usagestats.UsageEventsDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

sealed interface IngestResult {
    data class Success(val sessionCount: Int) : IngestResult

    /** Access is off, or was revoked while this run was reading (TRK-13). Nothing was written. */
    data object NoUsageAccess : IngestResult

    /** The OS returned no events. Stored data and the checkpoint are unchanged. */
    data object NothingNew : IngestResult

    /**
     * The run failed (database, OS or DataStore error). Stored data stays as it was before the run; callers keep
     * showing it and offer a retry. Only [UsageRepository.refresh] produces this; the ingester itself throws.
     */
    data class Failed(val cause: Throwable) : IngestResult
}

/**
 * Copies the OS usage log into Room. Called by the periodic worker (core:work) and when the UI opens/refreshes.
 *
 * Strategy (docs/USAGE_TRACKING.md#ingestion): recompute from raw events and REPLACE stored sessions from a cutoff
 * instant on. Stored history before the cutoff is never deleted (TRK-14):
 *   - query from the start of the last successful run's day (first run: [INITIAL_BACKFILL_DAYS] days back)
 *   - the log is TRUSTED to reach back to that start only with a checkpoint at most [SAFE_RECOMPUTE_DAYS] old;
 *     otherwise coverage starts at the first event the OS actually returned (older events may be purged)
 *   - without a checkpoint, stored rows have unknown provenance (OS restore/transfer, cleared app state): new data
 *     only fills in after the latest stored session
 *   - an untrusted run records its cutoff as a floor, so a later refresh can't rewrite what it kept
 * Idempotent and serialized with a mutex, so worker + UI racing is harmless.
 */
@Singleton
class UsageIngestor @Inject constructor(
    private val eventsDataSource: UsageEventsDataSource,
    private val usageAccessChecker: UsageAccessChecker,
    private val installedApps: InstalledAppsDataSource,
    private val sessionDao: UsageSessionDao,
    private val appDao: AppDao,
    private val checkpoint: IngestionCheckpointDataSource,
    private val policies: IngestionPolicies,
    private val unlocks: UnlockEventDao,
    private val timeSource: TimeSource,
    @Dispatcher(AppDispatchers.Default) private val defaultDispatcher: CoroutineDispatcher,
) {
    private val mutex = Mutex()

    /** ARCH-06: package → (info, read at). One PackageManager call per app per [APP_INFO_TTL_MILLIS]; mutex-guarded. */
    private val appInfoCache = HashMap<String, Pair<InstalledAppInfo?, Long>>()

    /** DATA-08: runs [block] while no ingestion runs, so an import and a refresh never interleave. */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    /**
     * DNT-04 / DNT-07: refreshes (best effort) and then runs [block] before any other ingestion, so a change of
     * tracking policy starts from up-to-date data and no run assembled before it can write after it.
     */
    @Suppress("TooGenericExceptionCaught") // best-effort pre-policy refresh; cancellation must still propagate
    suspend fun <T> afterIngest(block: suspend () -> T): T = mutex.withLock {
        try {
            ingestLocked()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Policy update still proceeds if the pre-refresh failed (e.g. missing usage access or transient OS error).
        }
        block()
    }

    suspend fun ingest(): IngestResult = mutex.withLock { ingestLocked() }

    private suspend fun ingestLocked(): IngestResult {
        if (!usageAccessChecker.hasUsageAccess()) return IngestResult.NoUsageAccess
        val now = timeSource.nowMillis()
        val zone = timeSource.zone()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val lastIngestedAt = checkpoint.lastIngestedAtNow()
        val queryFrom = fromDay(lastIngestedAt, today, zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val events = readEvents(queryFrom, now)
        return when {
            events == null -> IngestResult.NoUsageAccess

            // Guard: an empty log must never wipe stored days. Without access the OS also returns an empty log, so
            // tell a revoke during this run apart from a genuinely empty log.
            events.isEmpty() ->
                if (usageAccessChecker.hasUsageAccess()) IngestResult.NothingNew else IngestResult.NoUsageAccess

            else -> store(events, lastIngestedAt, queryFrom, now, today, zone)
        }
    }

    /** The OS log for [from, to), or null when access was revoked between the check and the query. */
    private suspend fun readEvents(from: Long, to: Long): List<RawUsageEvent>? = try {
        eventsDataSource.events(from, to)
    } catch (_: SecurityException) {
        null
    }

    private suspend fun store(
        events: List<RawUsageEvent>,
        lastIngestedAt: Long?,
        queryFrom: Long,
        now: Long,
        today: LocalDate,
        zone: ZoneId,
    ): IngestResult {
        val plan = plan(
            lastIngestedAt = lastIngestedAt,
            queryFrom = queryFrom,
            firstEventAt = events.minOf { it.timestampMillis },
            protectedUntil = checkpoint.protectedUntilNow(),
            latestStoredEnd = if (lastIngestedAt == null) sessionDao.latestSessionEnd() else null,
            now = now,
            today = today,
            zone = zone,
        )
        val computed = withContext(defaultDispatcher) {
            UsageSessionizer.sessionize(events, plan.sessionizeFrom, now, zone)
                .mapNotNull { it.startingNoEarlierThan(plan.replaceFrom) }
        }
        // DNT-02: the current policies, read under the same lock that every policy change takes.
        val (effectivePolicies, clampedCountedUntil) = clampFutureCountedUntil(policies.current(), now)
        val outcome = TrackingPolicies.apply(computed, effectivePolicies)
        val sessions = outcome.sessions
        // Metadata first: if the session write fails, extra app rows are harmless; the reverse would leave sessions
        // without labels/exclusion flags that no later run refreshes.
        refreshMetadata(sessions.map { it.packageName }.toSet(), now)
        sessionDao.replaceFrom(
            cutoffMillis = plan.replaceFrom,
            minDayEpoch = Instant.ofEpochMilli(plan.replaceFrom).atZone(zone).toLocalDate().toEpochDay() -
                DAY_INDEX_MARGIN,
            sessions = sessions.map {
                UsageSessionEntity(
                    packageName = it.packageName,
                    startMillis = it.startMillis,
                    endMillis = it.endMillis,
                    dayEpoch = it.day.toEpochDay(),
                )
            },
        )
        // TRK-06: every unlock in the log; ones already stored are skipped, so overlapping reads count once.
        unlocks.insert(unlockEvents(events))
        val countedUntil = clampedCountedUntil + outcome.countedUntil
        if (outcome.totals.isNotEmpty() || countedUntil.isNotEmpty()) {
            policies.addCounted(outcome.totals, countedUntil)
        }
        // Checkpoint last, after the data is durable.
        checkpoint.recordSuccess(now, protectedUntil = if (plan.trusted) null else plan.replaceFrom)
        return IngestResult.Success(sessions.size)
    }

    /**
     * REV-07: if the clock moved backwards past a DAILY_TOTALS policy's counted_until_ms, clamp it back to [now] so
     * subsequent usage isn't silently dropped until the old clock catches up.
     */
    private fun clampFutureCountedUntil(
        policies: List<TrackingPolicyEntity>,
        now: Long,
    ): Pair<List<TrackingPolicyEntity>, Map<String, Long>> {
        val clamped = policies
            .filter { it.mode == PrivacyDao.DAILY_TOTALS && it.countedUntilMs > now }
            .associate { it.packageName to now }
        val updated = if (clamped.isEmpty()) {
            policies
        } else {
            policies.map { policy ->
                if (policy.packageName in clamped) policy.copy(countedUntilMs = now) else policy
            }
        }
        return updated to clamped
    }

    /**
     * Label/category/installed for packages in this batch. User columns are preserved (see AppDao.upsertMetadata).
     * REV-01: a package the OS no longer reports gets fallback values here, but AppDao applies them only to a
     * never-seen package; a stored app is just marked uninstalled and keeps its cached label, category and exclusion.
     */
    private suspend fun refreshMetadata(packages: Set<String>, now: Long) {
        if (packages.isEmpty()) return
        val defaults = installedApps.excludedByDefault()
        val entities = packages.map { pkg ->
            val info = cachedAppInfo(pkg, now)
            AppEntity(
                packageName = pkg,
                label = info?.label ?: pkg,
                systemCategory = (info?.systemCategory ?: SystemAppCategory.UNDEFINED).name,
                isInstalled = info != null,
                // Never seen and not visible to us (no launcher icon) => a system component such as a permission
                // dialog: hide. For a stored app (since uninstalled) only isInstalled applies.
                excludedByDefault = pkg in defaults || info == null,
                firstSeenMillis = now,
            )
        }
        appDao.upsertMetadata(entities)
    }

    /**
     * Labels and install state change rarely (an update, an uninstall); within [APP_INFO_TTL_MILLIS] the cached
     * answer is used. The process rarely lives that long in the background, so stale values are short-lived.
     */
    private suspend fun cachedAppInfo(pkg: String, now: Long): InstalledAppInfo? {
        appInfoCache[pkg]?.let { (info, at) -> if (now - at in 0 until APP_INFO_TTL_MILLIS) return info }
        return installedApps.appInfo(pkg).also { appInfoCache[pkg] = it to now }
    }

    /**
     * What one run may rewrite.
     * @property sessionizeFrom where the event log is known to be complete (sessionizer window start).
     * @property replaceFrom stored sessions from here on are replaced; everything before stays.
     * @property trusted the log is trusted back to the query start; untrusted runs persist [replaceFrom] as a floor.
     */
    data class IngestionPlan(val sessionizeFrom: Long, val replaceFrom: Long, val trusted: Boolean)

    companion object {
        /** How far back the first run looks. The OS rarely has more; asking costs nothing. */
        const val INITIAL_BACKFILL_DAYS = 9L

        /** Days we trust the OS still has the complete raw event log for. */
        const val SAFE_RECOMPUTE_DAYS = 3L

        /** How long a PackageManager answer is reused (ARCH-06). */
        private const val APP_INFO_TTL_MILLIS = 6L * 60 * 60 * 1000

        /** Day-index margin below the cutoff day; covers sessions recorded in a zone up to 2 days apart. */
        private const val DAY_INDEX_MARGIN = 2L

        /**
         * First day to query. Pure, so the policy is unit-tested (UsageIngestorPolicyTest). Always the last run's
         * day: whether its start is still covered by the OS log is decided by [plan], from the events returned.
         */
        fun fromDay(lastIngestedAt: Long?, today: LocalDate, zone: ZoneId): LocalDate {
            if (lastIngestedAt == null) return today.minusDays(INITIAL_BACKFILL_DAYS)
            return Instant.ofEpochMilli(lastIngestedAt).atZone(zone).toLocalDate()
                .coerceAtMost(today) // clock moved backwards
        }

        /** Coverage and replacement policy (TRK-14). Pure, unit-tested in UsageIngestorPolicyTest. */
        @Suppress("LongParameterList")
        fun plan(
            lastIngestedAt: Long?,
            queryFrom: Long,
            firstEventAt: Long,
            protectedUntil: Long?,
            latestStoredEnd: Long?,
            now: Long,
            today: LocalDate,
            zone: ZoneId,
        ): IngestionPlan {
            val trusted = lastIngestedAt != null &&
                ChronoUnit.DAYS.between(fromDay(lastIngestedAt, today, zone), today) <= SAFE_RECOMPUTE_DAYS
            // Untrusted: a PAUSE as first event can't be extended back to the query start (it may be days earlier).
            val sessionizeFrom = if (trusted) queryFrom else maxOf(queryFrom, firstEventAt)
            val replaceFrom = maxOf(
                sessionizeFrom,
                protectedUntil ?: Long.MIN_VALUE,
                // No checkpoint: stored rows (restored, or kept from an earlier install) win over this phone's log.
                latestStoredEnd ?: Long.MIN_VALUE,
            ).coerceAtMost(now)
            return IngestionPlan(sessionizeFrom = sessionizeFrom, replaceFrom = replaceFrom, trusted = trusted)
        }

        private fun UsageSession.startingNoEarlierThan(cutoff: Long): UsageSession? = when {
            endMillis <= cutoff -> null
            startMillis < cutoff -> copy(startMillis = cutoff)
            else -> this
        }
    }
}

/** TRK-06: an unlock is the keyguard going away (KEYGUARD_HIDDEN), one per instant. */
internal fun unlockEvents(events: List<RawUsageEvent>): List<UnlockEventEntity> =
    events.filter { it.type == RawEventType.KEYGUARD_HIDDEN }.map { UnlockEventEntity(it.timestampMillis) }.distinct()
