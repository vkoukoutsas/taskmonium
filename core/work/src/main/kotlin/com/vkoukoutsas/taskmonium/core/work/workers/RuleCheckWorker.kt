package com.vkoukoutsas.taskmonium.core.work.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vkoukoutsas.taskmonium.core.data.diagnostics.DiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.domain.CheckRuleNotificationsUseCase
import com.vkoukoutsas.taskmonium.core.domain.PredictLimitHitUseCase
import com.vkoukoutsas.taskmonium.core.domain.RuleNotification
import com.vkoukoutsas.taskmonium.core.domain.RuleNotificationKind
import com.vkoukoutsas.taskmonium.core.work.notifications.RuleNotifier
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration

/**
 * GOAL-06: every 15 minutes (WorkManager's shortest period), pull fresh usage, evaluate the rules and post the
 * notifications that are due: limit warnings at 80 % / 100 % and the daily goal reminder. Each is sent once
 * (NotificationLogRepository).
 *
 * D-6 / ARCH-05: the job only exists while at least one rule can notify ([RuleCheckScheduler]); without such rules the
 * app is not woken 96 times a day. RES-06 / D-4: a failing run is recorded for Diagnostics and retried at the next
 * period instead of failing silently.
 */
@HiltWorker
internal class RuleCheckWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val checkRules: CheckRuleNotificationsUseCase,
    private val notifier: RuleNotifier,
    private val diagnostics: DiagnosticsRepository,
    private val predictLimitHit: PredictLimitHitUseCase,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!notifier.canPost()) return Result.success() // nothing to show; the next run checks again
        // A periodic job is not retried with backoff: a failed run is recorded and the next period runs normally.
        diagnostics.recordRun(NAME, runAttemptCount, maxAttempts = 0) {
            deliver(checkRules.due(), notifier::post, checkRules::markPosted)
            predictedDelay(predictLimitHit())?.let(::schedulePredicted)
            RunResult.Done
        }
        return Result.success()
    }

    /**
     * GOAL-06b: one check when the app in front crosses its limit's next threshold. From the periodic run it replaces
     * an older prediction; from a predicted run it is appended, so the running one is not cancelled.
     */
    private fun schedulePredicted(delayMillis: Long) {
        val predicted = TAG_PREDICTED in tags
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            UNIQUE_PREDICTED,
            if (predicted) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<RuleCheckWorker>()
                .setInitialDelay(Duration.ofMillis(delayMillis))
                .addTag(TAG_PREDICTED)
                .build(),
        )
    }

    companion object {
        const val UNIQUE_PERIODIC = "rule-check-periodic"
        const val UNIQUE_PREDICTED = "rule-check-predicted"
        private const val TAG_PREDICTED = "rule-check-predicted"
        const val NAME = "Goal check"

        fun periodicRequest(): PeriodicWorkRequest = PeriodicWorkRequestBuilder<RuleCheckWorker>(INTERVAL).build()

        /** WorkManager's shortest period: reminders land within about a quarter hour of their time. */
        private val INTERVAL: Duration = Duration.ofMinutes(15)
    }
}

/**
 * RES-06: the order of posting and recording, for a process that dies in between. Reminders and "goal reached" are
 * recorded first: a missed reminder is better than the same one again 15 minutes later. Limit warnings are recorded
 * after posting: a repeated 100 % warning is better than a missed one.
 */
internal suspend fun deliver(
    due: List<RuleNotification>,
    post: (List<RuleNotification>) -> List<RuleNotification>,
    markPosted: suspend (List<RuleNotification>) -> Unit,
) {
    if (due.isEmpty()) return
    val (limits, once) = due.partition { it.kind in LIMIT_KINDS }
    if (once.isNotEmpty()) markPosted(once)
    val posted = post(once + limits)
    markPosted(posted.filter { it.kind in LIMIT_KINDS })
}

/**
 * GOAL-06b (A-GOAL-06b): when to run the predicted check, a little after the predicted crossing so the usage is past
 * it; null when the next periodic check comes first anyway (it predicts again if the app is still open).
 */
internal fun predictedDelay(untilHitMillis: Long?): Long? =
    untilHitMillis?.takeIf { it < PERIODIC_MS }?.let { (it + MARGIN_MS).coerceAtLeast(MIN_DELAY_MS) }

private const val PERIODIC_MS = 15 * 60_000L
private const val MARGIN_MS = 20_000L
private const val MIN_DELAY_MS = 30_000L

private val LIMIT_KINDS = setOf(RuleNotificationKind.LIMIT_WARNING, RuleNotificationKind.LIMIT_REACHED)
