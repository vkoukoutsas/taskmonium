package com.vkoukoutsas.taskmonium.core.work.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import com.vkoukoutsas.taskmonium.core.data.diagnostics.DiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.retention.UsageHistoryCleanup
import com.vkoukoutsas.taskmonium.core.domain.FinalizeRuleResultsUseCase
import com.vkoukoutsas.taskmonium.core.work.notifications.AchievementCelebrator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration

/**
 * Copies new OS usage events into Room. WorkManager guarantees it runs eventually (even after the app is killed
 * or the phone reboots). No network needed: everything is on-device.
 *
 * GOAL-20: after each copy, goal windows that became final are stored ([FinalizeRuleResultsUseCase]); the first run
 * after installing schema 11 works out the goal history once (GOAL-18). Recorded as its own job in Diagnostics.
 * DATA-02: then history older than the chosen retention is removed (also its own job), but only when the goal
 * history was stored in that run (REV-04).
 */
@HiltWorker
internal class UsageIngestionWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val usageRepository: UsageRepository,
    private val diagnostics: DiagnosticsRepository,
    private val finalizeResults: FinalizeRuleResultsUseCase,
    private val celebrateAchievements: AchievementCelebrator,
    private val cleanUpHistory: UsageHistoryCleanup,
) : CoroutineWorker(appContext, params) {

    // Cancellation propagates from refresh(): WorkManager stopped us (constraints no longer met) and reschedules.
    override suspend fun doWork(): Result {
        val result = diagnostics.recordRun(NAME, runAttemptCount, MAX_ATTEMPTS) {
            when (val ingest = usageRepository.refresh()) {
                is IngestResult.Success, IngestResult.NothingNew -> RunResult.Done

                // Not an error to retry: the user hasn't granted (or revoked) Usage access. Next period tries again.
                IngestResult.NoUsageAccess -> RunResult.Done

                is IngestResult.Failed -> RunResult.Failed(ingest.cause)
            }
        }
        // A failed goal-history run is recorded and tried again next hour; it never fails the usage copy.
        var finalized = false
        diagnostics.recordRun(GOAL_HISTORY, runAttemptCount, maxAttempts = 0) {
            finalizeResults()
            finalized = true
            celebrateAchievements() // ACH-04: what that run earned
            RunResult.Done
        }
        // DATA-02: after goal history, so finished goal windows are stored before their sessions go.
        // REV-04: only once they were stored; after a failed goal-history run the sessions stay until a run succeeds.
        if (finalized) {
            diagnostics.recordRun(RETENTION, runAttemptCount, maxAttempts = 0) {
                cleanUpHistory()
                RunResult.Done
            }
        }
        return result
    }

    companion object {
        const val UNIQUE_PERIODIC = "usage-ingestion-periodic"
        const val NAME = "Usage copy"
        const val GOAL_HISTORY = "Goal history"
        const val RETENTION = "History cleanup"
        private const val MAX_ATTEMPTS = 3
        private val INITIAL_BACKOFF: Duration = Duration.ofMinutes(5)
        val PERIOD: Duration = Duration.ofHours(6)

        /**
         * SYNC-01: every six hours is plenty: the OS keeps several days of events, and the app reads what is new when
         * it is opened. The background run keeps goal checks and widgets roughly current while the app stays closed.
         */
        fun periodicRequest(): PeriodicWorkRequest = PeriodicWorkRequestBuilder<UsageIngestionWorker>(PERIOD)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, INITIAL_BACKOFF)
            .build()
    }
}
