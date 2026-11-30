package com.vkoukoutsas.taskmonium.core.work.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import com.vkoukoutsas.taskmonium.core.domain.CheckRuleNotificationsUseCase
import com.vkoukoutsas.taskmonium.core.work.notifications.RuleNotifier
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration

/**
 * GOAL-06: every 15 minutes (WorkManager's shortest period), pull fresh usage, evaluate the rules and post the
 * notifications that are due: limit warnings at 80 % / 100 % and the daily goal reminder. Each is sent once
 * (NotificationLogRepository). Without enabled rules a run only reads the rules table.
 */
@HiltWorker
internal class RuleCheckWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val checkRules: CheckRuleNotificationsUseCase,
    private val notifier: RuleNotifier,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!notifier.canPost()) return Result.success() // nothing to show; the next run checks again
        val posted = notifier.post(checkRules.due())
        checkRules.markPosted(posted)
        return Result.success()
    }

    companion object {
        const val UNIQUE_PERIODIC = "rule-check-periodic"

        fun periodicRequest(): PeriodicWorkRequest = PeriodicWorkRequestBuilder<RuleCheckWorker>(INTERVAL).build()

        /** WorkManager's shortest period: reminders land within about a quarter hour of their time. */
        private val INTERVAL: Duration = Duration.ofMinutes(15)
    }
}
