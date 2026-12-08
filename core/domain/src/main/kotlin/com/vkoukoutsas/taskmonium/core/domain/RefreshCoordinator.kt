package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SYNC-01: reads screen time and Health Connect only when what is stored is older than a caller's limit. The age is
 * the later of the last successful read (stored, so it survives the process: "when the app was last open") and the
 * last successful attempt in this process (an empty screen-time log stores nothing but still counts). A failed read
 * is never remembered, so the next caller tries again instead of taking stale numbers as fresh.
 *
 * Opening a screen uses [USAGE_ON_OPEN] / [FITNESS_ON_OPEN]; pull-to-refresh, "Sync now" and the periodic workers
 * read directly (`force`). A skipped read answers as "nothing new", which every caller already handles.
 */
@Singleton
class RefreshCoordinator @Inject constructor(
    private val usage: UsageRepository,
    private val fitness: FitnessRepository,
    private val timeSource: TimeSource,
) {
    private val usageAttempt = AtomicLong(NEVER)
    private val fitnessAttempt = AtomicLong(NEVER)

    /** Copies new screen time unless the last read is younger than [maxAge]; [force] always reads. */
    suspend fun refreshUsage(force: Boolean = false, maxAge: Duration = USAGE_ON_OPEN): IngestResult {
        val now = timeSource.nowMillis()
        return when {
            !usage.hasUsageAccess() -> IngestResult.NoUsageAccess

            !force && usageAge(now) < maxAge.toMillis() -> IngestResult.NothingNew

            else -> usage.refresh().also { result ->
                if (result is IngestResult.Success || result == IngestResult.NothingNew) usageAttempt.set(now)
            }
        }
    }

    /** Catches up with Health Connect unless the last sync is younger than [maxAge]; [force] always syncs. */
    suspend fun syncFitness(force: Boolean = false, maxAge: Duration = FITNESS_ON_OPEN): FitnessSyncResult {
        val now = timeSource.nowMillis()
        if (!force && fitnessAge(now) < maxAge.toMillis()) return FitnessSyncResult.Success(0, 0)
        val result = fitness.sync()
        if (result is FitnessSyncResult.Success) fitnessAttempt.set(now)
        return result
    }

    /** Whether Health Connect data was read successfully within [maxAge] (no read happens). */
    suspend fun fitnessFreshWithin(maxAge: Duration): Boolean {
        val last = fitness.status.first().lastSyncAt ?: return false
        return timeSource.nowMillis() - last < maxAge.toMillis()
    }

    private suspend fun usageAge(now: Long): Long =
        now - maxOf(usage.lastRefreshedAt.first() ?: NEVER, usageAttempt.get())

    private suspend fun fitnessAge(now: Long): Long =
        now - maxOf(fitness.status.first().lastSyncAt ?: NEVER, fitnessAttempt.get())

    companion object {
        /** Screen time is cheap to read and expected to be current: at most every two minutes on open. */
        val USAGE_ON_OPEN: Duration = Duration.ofMinutes(2)

        /** Health Connect is the expensive read: at most every half hour on open. */
        val FITNESS_ON_OPEN: Duration = Duration.ofMinutes(30)

        /**
         * The 15-minute goal check reads Health Connect about once an hour: 55 minutes, so a check that runs a little
         * early does not push the read to the next quarter (75 minutes).
         */
        val FITNESS_FOR_GOAL_CHECK: Duration = Duration.ofMinutes(55)

        /** "Never": far enough back that any age counts as stale, without overflowing `now - NEVER`. */
        private const val NEVER = 0L
    }
}
