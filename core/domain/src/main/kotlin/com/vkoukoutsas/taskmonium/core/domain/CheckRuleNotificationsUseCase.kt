package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.NotificationLogRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDateTime
import javax.inject.Inject

/**
 * GOAL-06, run by the background check: pulls fresh usage, evaluates every rule and returns the notifications that
 * are due and not sent yet ([RuleNotificationPlanner]). After posting them, call [markPosted].
 *
 * Nothing is due without enabled rules, without usage access, or when the refresh failed: stale numbers could
 * claim a goal wasn't started when it was.
 */
class CheckRuleNotificationsUseCase @Inject constructor(
    private val usageRepository: UsageRepository,
    private val ruleRepository: UsageRuleRepository,
    private val observeRuleProgress: ObserveRuleProgressUseCase,
    private val notificationLog: NotificationLogRepository,
    private val timeSource: TimeSource,
) {
    suspend fun due(): List<RuleNotification> {
        val hasRules = ruleRepository.observeRules().first().any { it.enabled }
        val fresh = hasRules && when (usageRepository.refresh()) {
            is IngestResult.Success, IngestResult.NothingNew -> true
            IngestResult.NoUsageAccess, is IngestResult.Failed -> false
        }
        if (!fresh) return emptyList()
        val clock = ClockSnapshot(timeSource.nowMillis(), timeSource.zone())
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock.nowMillis), clock.zone)
        return RuleNotificationPlanner.plan(observeRuleProgress(clock).first(), now, notificationLog.sentKeys())
    }

    suspend fun markPosted(notifications: List<RuleNotification>) {
        val today = ClockSnapshot(timeSource.nowMillis(), timeSource.zone()).today
        notificationLog.markSent(notifications.flatMap { it.keys }, today)
    }
}
