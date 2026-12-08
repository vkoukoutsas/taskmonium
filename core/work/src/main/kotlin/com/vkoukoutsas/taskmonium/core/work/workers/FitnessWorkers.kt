package com.vkoukoutsas.taskmonium.core.work.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vkoukoutsas.taskmonium.core.data.diagnostics.DiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthConnectSync
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessImportScheduler
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Duration
import javax.inject.Inject

/**
 * FIT-07: hourly catch-up from Health Connect (from the last day with data to now). Without fitness turned on, a
 * connection or the background permission it does nothing; the Fitness tab syncs when it opens anyway.
 */
@HiltWorker
internal class FitnessSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val fitness: FitnessRepository,
    private val userData: UserDataRepository,
    private val diagnostics: DiagnosticsRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!userData.userPreferences.first().fitnessEnabled) return Result.success()
        return diagnostics.recordRun(NAME, runAttemptCount, MAX_ATTEMPTS) {
            when (val result = fitness.sync()) {
                is FitnessSyncResult.Failed -> RunResult.Failed(result.cause)

                // Health Connect asked to wait: do not enqueue history import right away; the next run tries again.
                FitnessSyncResult.RateLimited -> RunResult.Done

                // Not connected, no background permission, or synced cleanly: the next run tries again.
                else -> {
                    fitness.importIfNeeded()
                    RunResult.Done
                }
            }
        }
    }

    companion object {
        const val UNIQUE_PERIODIC = "fitness-sync-periodic"
        const val NAME = "Fitness sync"
        private const val MAX_ATTEMPTS = 3
        val PERIOD: Duration = Duration.ofHours(6)

        /**
         * SYNC-01: every six hours, and only while the phone is idle (screen off, not in use), so a Health Connect read
         * never competes with the user. Opening the app reads what is newer anyway. WorkManager allows no backoff on
         * an idle job: a retry waits for the next idle window, which is gentler still.
         */
        fun periodicRequest(): PeriodicWorkRequest = PeriodicWorkRequestBuilder<FitnessSyncWorker>(PERIOD)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresDeviceIdle(true).build())
            .build()
    }
}

/**
 * FIT-06: the history import, from today back to the oldest Health Connect record. One unique job: it reads chunk
 * after chunk and saves its cursor after each, so a stop (Doze, reboot, rate limit) loses nothing. When Health
 * Connect asks to slow down it retries later with backoff.
 */
@HiltWorker
internal class FitnessHistoryImportWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val sync: HealthConnectSync,
    private val diagnostics: DiagnosticsRepository,
) : CoroutineWorker(appContext, params) {

    // A crash would lose the retry schedule; the cursor is already saved, so a retry is all that's needed.
    override suspend fun doWork(): Result = diagnostics.recordRun(NAME, runAttemptCount, MAX_ATTEMPTS) {
        when (val result = sync.importHistory()) {
            is FitnessSyncResult.Success -> RunResult.Done

            // HCD-03: this run's read budget is used up; the hourly sync schedules the import again and it resumes.
            FitnessSyncResult.Paused -> RunResult.Done

            FitnessSyncResult.RateLimited -> RunResult.Retry

            is FitnessSyncResult.Failed -> RunResult.Failed(result.cause)

            // No permission (also: no background permission while the app is closed) or no Health Connect:
            // the next sync or app start schedules the import again.
            FitnessSyncResult.NotConnected, FitnessSyncResult.Unavailable -> RunResult.Done
        }
    }

    companion object {
        const val UNIQUE_NAME = "fitness-history-import"
        const val NAME = "Fitness history import"
        private const val MAX_ATTEMPTS = 8

        fun request(): OneTimeWorkRequest = OneTimeWorkRequestBuilder<FitnessHistoryImportWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofMinutes(1))
            .build()
    }
}

/** [FitnessImportScheduler] over WorkManager: one import at a time; a running one is kept. */
internal class WorkManagerFitnessImportScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : FitnessImportScheduler {
    override fun scheduleImport() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            FitnessHistoryImportWorker.UNIQUE_NAME,
            ExistingWorkPolicy.KEEP,
            FitnessHistoryImportWorker.request(),
        )
    }
}
