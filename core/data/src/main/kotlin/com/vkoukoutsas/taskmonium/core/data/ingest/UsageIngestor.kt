package com.vkoukoutsas.taskmonium.core.data.ingest

import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.SystemAppCategory
import com.vkoukoutsas.taskmonium.core.usagestats.InstalledAppsDataSource
import com.vkoukoutsas.taskmonium.core.usagestats.UsageAccessChecker
import com.vkoukoutsas.taskmonium.core.usagestats.UsageEventsDataSource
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
    data object NoUsageAccess : IngestResult
    data object NothingNew : IngestResult
}

/**
 * Copies the OS usage log into Room. Called by the periodic worker (core:work) and when the UI opens/refreshes.
 *
 * Strategy (docs/USAGE_TRACKING.md#ingestion): recompute WHOLE DAYS from raw events and replace them.
 *   - fromDay = the day of the last successful run (so sessions open at that time / crossing midnight get fixed)
 *   - first run: backfill [INITIAL_BACKFILL_DAYS] days (as far as the OS still has events)
 *   - if the last run is older than [SAFE_RECOMPUTE_DAYS], the OS may already have purged part of that day:
 *     start from the NEXT day instead, never deleting rows the OS can't give us back.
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
    private val timeSource: TimeSource,
    @Dispatcher(AppDispatchers.Default) private val defaultDispatcher: CoroutineDispatcher,
) {
    private val mutex = Mutex()

    suspend fun ingest(): IngestResult = mutex.withLock {
        if (!usageAccessChecker.hasUsageAccess()) return IngestResult.NoUsageAccess

        val now = timeSource.nowMillis()
        val zone = timeSource.zone()
        val today = timeSource.today()
        val fromDay = fromDay(checkpoint.lastIngestedAtNow(), today, zone)
        val windowStart = fromDay.atStartOfDay(zone).toInstant().toEpochMilli()

        val events = eventsDataSource.events(windowStart, now)
        // Guard: an empty log (OS hiccup, access revoked between the check and the query) must never wipe stored days.
        if (events.isEmpty()) return IngestResult.NothingNew

        val sessions = withContext(defaultDispatcher) {
            UsageSessionizer.sessionize(events, windowStart, now, zone)
        }
        sessionDao.replaceFromDay(
            fromDayEpoch = fromDay.toEpochDay(),
            sessions = sessions.map {
                UsageSessionEntity(
                    packageName = it.packageName,
                    startMillis = it.startMillis,
                    endMillis = it.endMillis,
                    dayEpoch = it.day.toEpochDay(),
                )
            },
        )
        refreshMetadata(sessions.map { it.packageName }.toSet(), now)
        checkpoint.setLastIngestedAt(now)
        IngestResult.Success(sessions.size)
    }

    /** Label/category/installed for packages in this batch. User columns are preserved (see AppDao.upsertMetadata). */
    private suspend fun refreshMetadata(packages: Set<String>, now: Long) {
        if (packages.isEmpty()) return
        val defaults = installedApps.excludedByDefault()
        val entities = packages.map { pkg ->
            val info = installedApps.appInfo(pkg)
            AppEntity(
                packageName = pkg,
                label = info?.label ?: pkg,
                systemCategory = (info?.systemCategory ?: SystemAppCategory.UNDEFINED).name,
                isInstalled = info != null,
                // Not visible to us (no launcher icon) => a system component such as a permission dialog: hide.
                excludedByDefault = pkg in defaults || info == null,
                firstSeenMillis = now,
            )
        }
        appDao.upsertMetadata(entities)
    }

    companion object {
        /** How far back the first run looks. The OS rarely has more; asking costs nothing. */
        const val INITIAL_BACKFILL_DAYS = 9L

        /** Days we trust the OS still has the complete raw event log for. */
        const val SAFE_RECOMPUTE_DAYS = 3L

        /** First day to recompute. Pure, so the policy is unit-tested (UsageIngestorPolicyTest). */
        fun fromDay(lastIngestedAt: Long?, today: LocalDate, zone: ZoneId): LocalDate {
            if (lastIngestedAt == null) return today.minusDays(INITIAL_BACKFILL_DAYS)
            val lastDay = Instant.ofEpochMilli(lastIngestedAt).atZone(zone).toLocalDate()
                .coerceAtMost(today) // clock moved backwards
            val age = ChronoUnit.DAYS.between(lastDay, today)
            return if (age <= SAFE_RECOMPUTE_DAYS) lastDay else lastDay.plusDays(1)
        }
    }
}
