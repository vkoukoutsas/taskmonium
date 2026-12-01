package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * CUS-09 (D4): the "Done" / "+1 glass" button of a custom goal's reminder. Logs one step for today, never unchecks a
 * goal that is already done, and returns the title and text of the notification that replaces the reminder
 * ("Logged. 6 of 8 glasses."). Null when nothing was logged (rule gone, not a custom goal, already done).
 */
class LogFromNotificationUseCase @Inject constructor(
    private val logCustomGoal: LogCustomGoalUseCase,
    private val observeRuleProgress: ObserveRuleProgressUseCase,
    private val timeSource: TimeSource,
) {
    @Suppress("ReturnCount")
    suspend operator fun invoke(ruleId: Long): Pair<String, String>? {
        logCustomGoal.quickLog(ruleId, uncheck = false) ?: return null
        val clock = ClockSnapshot(timeSource.nowMillis(), timeSource.zone())
        val item = observeRuleProgress(clock).first().firstOrNull { it.rule.id == ruleId } ?: return null
        return CustomNotificationTexts.logged(item)
    }
}
