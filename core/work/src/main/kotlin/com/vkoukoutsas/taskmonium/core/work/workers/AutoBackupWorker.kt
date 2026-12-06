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
import com.vkoukoutsas.taskmonium.core.data.repository.AutoBackupRepository
import com.vkoukoutsas.taskmonium.core.model.AutoBackupOutcome
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException
import java.time.Duration

/**
 * D-2 / DATA-15 (scaled down): a daily check that writes the weekly backup to the user's folder when one is due. Off
 * (no folder) or not due, it returns at once without touching the database. Runs only while the battery and storage
 * are not low, so it fits the D-6 battery budget (one short job a day, one database copy a week).
 */
@HiltWorker
internal class AutoBackupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val backups: AutoBackupRepository,
    private val diagnostics: DiagnosticsRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = diagnostics.recordRun(NAME, runAttemptCount, MAX_ATTEMPTS) {
        when (val outcome = backups.run()) {
            is AutoBackupOutcome.Failed -> RunResult.Failed(IOException(outcome.reason))
            else -> RunResult.Done
        }
    }

    companion object {
        const val UNIQUE_PERIODIC = "auto-backup-daily-check"
        const val NAME = "Automatic backup"

        /** One retry an hour later (a folder app that was busy); after that the next daily check tries again. */
        private const val MAX_ATTEMPTS = 1

        fun periodicRequest(): PeriodicWorkRequest = PeriodicWorkRequestBuilder<AutoBackupWorker>(Duration.ofDays(1))
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofHours(1))
            .build()
    }
}
