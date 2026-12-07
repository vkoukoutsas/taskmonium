package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.NotificationLogRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * CUS-09 (D4): the "Done" / "+1 glass" button of a custom goal's reminder. Logs one step for today, never unchecks a
 * goal that is already done, and returns the title and text of the notification that replaces the reminder
 * ("Logged. 6 of 8 glasses."). Null when nothing was logged (rule gone, not a custom goal, already done, or this
 * reminder's button was already handled).
 *
 * ARCH-08: only custom goals are evaluated (no screen-time or fitness aggregates inside the receiver's time budget),
 * and the handled reminder is recorded in the notification log, so a second tap after a process restart logs nothing.
 */
class LogFromNotificationUseCase @Inject constructor(
    private val logCustomGoal: LogCustomGoalUseCase,
    private val evaluateCustomGoals: EvaluateCustomGoalsUseCase,
    private val notificationLog: NotificationLogRepository,
    private val timeSource: TimeSource,
) {
    @Suppress("ReturnCount")
    suspend operator fun invoke(ruleId: Long, token: String): Pair<String, String>? {
        val clock = ClockSnapshot(timeSource.nowMillis(), timeSource.zone())
        val handledKey = "$token|logged"
        if (handledKey in notificationLog.sentKeys()) return null
        // Recorded first: a lost log after a crash is better than the same step twice (as in RES-06).
        notificationLog.markSent(listOf(handledKey), clock.today)
        logCustomGoal.quickLog(ruleId, uncheck = false) ?: return null
        // REV-03: a repeat-count goal answers with its current day or week, the window the step was logged in.
        val progress = evaluateCustomGoals.currentUnits(clock).first().firstOrNull { it.rule.id == ruleId }
            ?: return null
        val target = ObserveRuleProgressUseCase.describe(progress.rule, emptyMap(), emptyMap())
        return CustomNotificationTexts.logged(RuleProgressItem(progress, target))
    }

    /** Whether this reminder's button was already handled (the receiver then leaves the notification alone). */
    suspend fun isHandled(token: String): Boolean = "$token|logged" in notificationLog.sentKeys()
}
