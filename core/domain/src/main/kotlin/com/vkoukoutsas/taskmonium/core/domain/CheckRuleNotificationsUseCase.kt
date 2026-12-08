package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.NotificationLogRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import javax.inject.Inject

/**
 * GOAL-06 / FIT-14, run by the background check: refreshes the data of each area that has enabled rules, evaluates
 * the rules and returns the notifications that are due and not sent yet ([RuleNotificationPlanner]). After posting
 * them, call [markPosted].
 *
 * Each area is gated on its own refresh: without usage access or after a failed usage refresh no screen-time
 * notification is sent, and without a successful Health Connect sync (not connected, no background permission,
 * failure, fitness turned off) no fitness notification. Stale numbers could claim a goal wasn't started when it was.
 */
class CheckRuleNotificationsUseCase @Inject constructor(
    private val ruleRepository: UsageRuleRepository,
    private val observeRuleProgress: ObserveRuleProgressUseCase,
    private val notificationLog: NotificationLogRepository,
    private val timeSource: TimeSource,
    private val userDataRepository: UserDataRepository,
    private val refresh: RefreshCoordinator,
) {
    suspend fun due(): List<RuleNotification> {
        val rules = ruleRepository.observeRules().first()
        val byUid = rules.associateBy { it.uid }
        // CMB-05: a combined goal needs the areas of its parts refreshed; skip archived, part-only, and silent rules.
        val domains = rules.filter { !it.isArchived && !it.partOnly && it.canNotify }.flatMap { rule ->
            val parts = (rule.target as? RuleTarget.Combined)?.partUids.orEmpty().mapNotNull { byUid[it]?.domain }
            parts + rule.domain
        }.toSet()
        val preferences = userDataRepository.userPreferences.first()
        val fresh = buildSet {
            if (TrackingDomain.SCREEN_TIME in domains && usageIsFresh()) add(TrackingDomain.SCREEN_TIME)
            if (TrackingDomain.FITNESS in domains && preferences.fitnessEnabled && fitnessIsFresh()) {
                add(TrackingDomain.FITNESS)
            }
            // CUS-08: custom goals are logged in the app, so their numbers are always current.
            if (TrackingDomain.CUSTOM in domains) add(TrackingDomain.CUSTOM)
        }
        return if (fresh.isEmpty()) emptyList() else plan(fresh, preferences.celebrateFitnessGoals)
    }

    private suspend fun plan(fresh: Set<TrackingDomain>, celebrateFitness: Boolean): List<RuleNotification> {
        val clock = ClockSnapshot(timeSource.nowMillis(), timeSource.zone())
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock.nowMillis), clock.zone)
        val observed = observeRuleProgress(clock).first()
        // Compute muted parts before dropping met/impossible/inactive repeat-count combined goals (CMB-07).
        val muted = RuleNotificationPlanner.mutedParts(observed)
        val all = observed.mapNotNull { it.forNotifications() }
        // CMB-05: a combined goal only when every part's area is fresh, so a stale part can't look unmet.
        val items = all.filter { item ->
            if (item.domain == TrackingDomain.COMBINED) item.parts.all { it.domain in fresh } else item.domain in fresh
        }
        return RuleNotificationPlanner.plan(items, now, notificationLog.sentKeys(), celebrateFitness, muted)
    }

    suspend fun markPosted(notifications: List<RuleNotification>) {
        val today = ClockSnapshot(timeSource.nowMillis(), timeSource.zone()).today
        notificationLog.markSent(notifications.flatMap { it.keys }, today)
    }

    /**
     * CMB-07: a repeat-count goal reminds and alerts about its current day or week, as that day's or week's goal;
     * nothing once its count is met or out of reach.
     */
    private fun RuleProgressItem.forNotifications(): RuleProgressItem? {
        val repeat = progress.repeat ?: return this
        val current = repeat.current
        return if (current == null || repeat.isMet || !repeat.isPossible) null else copy(progress = current)
    }

    private suspend fun usageIsFresh(): Boolean = when (refresh.refreshUsage()) {
        is IngestResult.Success, IngestResult.NothingNew -> true
        IngestResult.NoUsageAccess, is IngestResult.Failed -> false
    }

    /**
     * SYNC-01: Health Connect is read at most once an hour, and only between [FITNESS_READS_FROM] and
     * [FITNESS_READS_UNTIL]; outside them the data counts as fresh only when a read within the hour stored it.
     */
    private suspend fun fitnessIsFresh(): Boolean {
        val time = Instant.ofEpochMilli(timeSource.nowMillis()).atZone(timeSource.zone()).toLocalTime()
        val maxAge = RefreshCoordinator.FITNESS_FOR_GOAL_CHECK
        return if (time.isBefore(FITNESS_READS_FROM) || !time.isBefore(FITNESS_READS_UNTIL)) {
            refresh.fitnessFreshWithin(maxAge)
        } else {
            refresh.syncFitness(maxAge = maxAge) is FitnessSyncResult.Success
        }
    }

    private companion object {
        /** SYNC-01: the goal check reads Health Connect only by day, when a reminder or "Goal reached" helps. */
        val FITNESS_READS_FROM: LocalTime = LocalTime.of(7, 0)
        val FITNESS_READS_UNTIL: LocalTime = LocalTime.of(22, 0)
    }
}
