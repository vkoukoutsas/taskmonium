package com.vkoukoutsas.taskmonium.core.work.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration

/**
 * Copies new OS usage events into Room. WorkManager guarantees it runs eventually (even after the app is killed
 * or the phone reboots). No network needed: everything is on-device.
 */
@HiltWorker
internal class UsageIngestionWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val usageRepository: UsageRepository,
) : CoroutineWorker(appContext, params) {

    // Cancellation propagates from refresh(): WorkManager stopped us (constraints no longer met) and reschedules.
    override suspend fun doWork(): Result = when (usageRepository.refresh()) {
        is IngestResult.Success, IngestResult.NothingNew -> Result.success()

        // Not an error to retry: the user hasn't granted (or revoked) Usage access. Next period tries again.
        IngestResult.NoUsageAccess -> Result.success()

        is IngestResult.Failed -> if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()
    }

    companion object {
        const val UNIQUE_PERIODIC = "usage-ingestion-periodic"
        private const val MAX_ATTEMPTS = 3
        private val INITIAL_BACKOFF: Duration = Duration.ofMinutes(5)

        /**
         * Hourly is plenty: the OS keeps several days of events, and the UI ingests on open anyway.
         * The battery cost is a few milliseconds of SQLite work per run.
         */
        fun periodicRequest(): PeriodicWorkRequest =
            PeriodicWorkRequestBuilder<UsageIngestionWorker>(Duration.ofHours(1))
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, INITIAL_BACKOFF)
                .build()
    }
}
