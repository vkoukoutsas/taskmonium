package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.TrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.OtherUsage
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import javax.inject.Inject

/**
 * Screen-time goals & limits against usage so far in each rule's current window: today for a daily rule, this week,
 * this month, or the custom dates. Used by the Goals tab (GOAL-01), App Detail (DET-05), Today (GOAL-04/05) and the
 * notification check (GOAL-06). Fitness rules are left to [EvaluateFitnessRulesUseCase].
 *
 * Windows are local days in the [ClockSnapshot]'s zone with the usage screen's clipped, non-hidden app totals
 * (RANGE-11), so a rule's "used" matches what the usage screen shows for the same days. Weeks follow the week
 * setting. App, category and total rules are evaluated independently: the same minutes count toward every rule that
 * covers them (GOAL-09). Categories are the apps' current ones.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EvaluateUsageRulesUseCase @Inject constructor(
    private val usageRepository: UsageRepository,
    private val ruleRepository: UsageRuleRepository,
    private val userDataRepository: UserDataRepository,
    private val trackingPolicies: TrackingPolicyRepository,
) {
    operator fun invoke(clock: ClockSnapshot): Flow<List<RuleProgress>> =
        ruleSets().flatMapLatest { forRuleSet(it, clock) }

    /** The rules and week setting all areas share; [ObserveRuleProgressUseCase] observes it once (ARCH-02). */
    fun ruleSets(): Flow<RuleSet> = observeRuleSet(ruleRepository, userDataRepository)

    fun forRuleSet(set: RuleSet, clock: ClockSnapshot): Flow<List<RuleProgress>> = set.evaluateWindows(
        clock = clock,
        select = { it.domain == TrackingDomain.SCREEN_TIME && it.repeat == null },
        observeWindow = { window ->
            val range = window.rangeUntil(clock)
            combine(
                usageRepository.observeAppUsageInRange(range),
                trackingPolicies.observeRetainedTotals(range.firstDay, range.lastDay),
            ) { apps, other -> withOther(apps, other.sumOf { it.foregroundMillis }) }
        },
        evaluate = ::evaluate,
    )

    companion object {
        /** Warn when this fraction of a limit is used. */
        const val WARNING_FRACTION = 0.8

        /** One result per rule, in the rules' order. Disabled rules come back as [RuleStatus.PAUSED]. */
        fun evaluate(
            rules: List<UsageRule>,
            usageByWindow: Map<DateWindow, List<AppUsage>>,
            today: LocalDate,
            weekFields: WeekFields = WeekFields.ISO,
        ): List<RuleProgress> = rules.map { rule ->
            val window = rule.period.windowFor(today, weekFields)
            val used = window?.let { usedMillisFor(rule.target, usageByWindow[it].orEmpty()) } ?: 0
            RuleProgress(
                rule = rule,
                used = used,
                status = status(rule, used, today, window),
                window = window,
                daysLeft = window?.daysLeft(today) ?: 0,
            )
        }

        /** Convenience for one set of app totals used for every window (tests, a single day). */
        fun evaluate(rules: List<UsageRule>, apps: List<AppUsage>, today: LocalDate): List<RuleProgress> {
            val windows = rules.mapNotNull { it.period.windowFor(today) }.distinct()
            return evaluate(rules, windows.associateWith { apps }, today)
        }

        /**
         * DNT-08: Other (kept daily totals of the window's recorded days) joins as a stand-in row
         * ([OtherUsage.PACKAGE], no category), so total screen-time goals count it and app and category goals don't.
         */
        fun withOther(apps: List<AppUsage>, otherMillis: Long): List<AppUsage> = if (otherMillis <= 0) {
            apps
        } else {
            apps + AppUsage(TrackedApp(OtherUsage.PACKAGE, "Other"), otherMillis, 0, 0)
        }

        fun usedMillisFor(target: RuleTarget, apps: List<AppUsage>): Long = when (target) {
            is RuleTarget.App -> apps.filter { it.app.packageName == target.packageName }.sumOf { it.foregroundMillis }

            is RuleTarget.CategoryTarget -> apps.filter { it.app.categoryId == target.categoryId }
                .sumOf { it.foregroundMillis }

            RuleTarget.TotalScreenTime -> apps.sumOf { it.foregroundMillis }

            RuleTarget.NoTarget, is RuleTarget.Fitness, is RuleTarget.Custom, is RuleTarget.Combined -> 0
        }

        /**
         * Thresholds are inclusive: exactly 80 % warns, exactly 100 % is exceeded or reached. A one-off goal (CUS-01)
         * not reached by its due day is [RuleStatus.OVERDUE]; a one-off cap simply ends then.
         */
        fun status(
            rule: UsageRule,
            used: Long,
            today: LocalDate,
            window: DateWindow? = rule.period.windowFor(today),
        ): RuleStatus {
            val limit = rule.targetAmount
            val dailyOff = rule.period == RulePeriod.Daily && today.dayOfWeek !in rule.activeDays
            val overdue = rule.isOverdue(today)
            return when {
                !rule.enabled -> RuleStatus.PAUSED

                window == null || dailyOff || (overdue && rule.type.isCap) -> RuleStatus.NOT_ACTIVE_TODAY

                rule.type == RuleType.MIN_GOAL -> when {
                    used >= limit -> RuleStatus.REACHED
                    overdue -> RuleStatus.OVERDUE
                    else -> RuleStatus.ON_TRACK
                }

                // LIMIT and MAX_GOAL from here on
                used >= limit -> RuleStatus.EXCEEDED

                used >= limit * WARNING_FRACTION -> RuleStatus.WARNING

                else -> RuleStatus.ON_TRACK
            }
        }
    }
}

/**
 * The window's days from their first local midnight up to now (a window never reaches into the future). REV-05: a
 * clock at the last millisecond of its day ([endOfDayClock]) stands for the whole day, so the range ends at the next
 * midnight (exclusive) and a session ending exactly at midnight counts in full.
 */
internal fun DateWindow.rangeUntil(clock: ClockSnapshot): TimeRange {
    val from = first.atStartOfDay(clock.zone).toInstant().toEpochMilli()
    val end = last.plusDays(1).atStartOfDay(clock.zone).toInstant().toEpochMilli()
    val nextMidnight = clock.today.plusDays(1).atStartOfDay(clock.zone).toInstant().toEpochMilli()
    val now = if (clock.nowMillis == nextMidnight - 1) nextMidnight else clock.nowMillis
    val to = minOf(end, now).coerceAtLeast(from)
    return TimeRange(from, to, first, minOf(last, clock.today).coerceAtLeast(first))
}

/**
 * REV-05: the clock as of the end of [day]: its "today" is [day], and ranges evaluated with it reach the next
 * midnight ([rangeUntil]), so nothing of the day's last millisecond is cut off.
 */
internal fun endOfDayClock(day: LocalDate, zone: ZoneId): ClockSnapshot =
    ClockSnapshot(day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1, zone)
