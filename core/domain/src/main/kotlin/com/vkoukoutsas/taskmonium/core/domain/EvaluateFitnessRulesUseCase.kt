package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.ActivityCluster
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.ActivitySession
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject

/** Stored fitness data of one rule window, up to now. */
data class FitnessWindowData(
    val range: TimeRange,
    val stepHours: List<FitnessHour>,
    val sessions: List<ActivitySession>,
)

/**
 * FIT-12: fitness goals against the data imported from Health Connect, over each rule's current window (today, this
 * week, this month or the custom dates), in the clock's zone. Same windows, weekdays and statuses as screen time.
 *  - steps: the sum of the stored hours in the window;
 *  - activity minutes: overlapping recordings count once ([ActivityCluster]), pauses excluded;
 *  - sessions: activities (clusters) that start in the window.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EvaluateFitnessRulesUseCase @Inject constructor(
    private val fitnessRepository: FitnessRepository,
    private val ruleRepository: UsageRuleRepository,
    private val userDataRepository: UserDataRepository,
) {
    operator fun invoke(clock: ClockSnapshot): Flow<List<RuleProgress>> = combine(
        ruleRepository.observeRules().map { rules -> rules.filter { it.domain == TrackingDomain.FITNESS } },
        userDataRepository.userPreferences.map { it.weekStart.weekFields(Locale.getDefault()) }.distinctUntilChanged(),
    ) { rules, weekFields -> rules to weekFields }
        .flatMapLatest { (rules, weekFields) ->
            val today = clock.today
            val windows = rules.mapNotNull { it.period.windowFor(today, weekFields) }.distinct()
            if (windows.isEmpty()) {
                flowOf(evaluate(rules, emptyMap(), today, weekFields))
            } else {
                combine(windows.map { window -> observeWindow(window, clock) }) { pairs ->
                    evaluate(rules, pairs.toMap(), today, weekFields)
                }
            }
        }

    private fun observeWindow(window: DateWindow, clock: ClockSnapshot): Flow<Pair<DateWindow, FitnessWindowData>> {
        val range = window.rangeUntil(clock)
        return combine(
            fitnessRepository.observeHours(FitnessMetric.STEPS, range),
            fitnessRepository.observeSessions(range),
        ) { hours, sessions -> window to FitnessWindowData(range, hours, sessions) }
    }

    companion object {
        fun evaluate(
            rules: List<UsageRule>,
            dataByWindow: Map<DateWindow, FitnessWindowData>,
            today: LocalDate,
            weekFields: WeekFields = WeekFields.ISO,
        ): List<RuleProgress> = rules.map { rule ->
            val window = rule.period.windowFor(today, weekFields)
            val data = window?.let { dataByWindow[it] }
            val target = rule.target as? RuleTarget.Fitness
            val used = if (data != null && target != null) used(target, data) else 0
            RuleProgress(
                rule = rule,
                used = used,
                status = EvaluateUsageRulesUseCase.status(rule, used, today, window),
                window = window,
                daysLeft = window?.daysLeft(today) ?: 0,
                // No step in Health Connect for the window yet is "no data", not "0 steps".
                hasData = rule.metric != RuleMetric.STEPS || data?.stepHours?.isNotEmpty() == true,
            )
        }

        /** In the metric's base unit: steps, milliseconds of activity, or a count of activities. */
        fun used(target: RuleTarget.Fitness, data: FitnessWindowData): Long = when (target.metric) {
            RuleMetric.STEPS -> data.stepHours.sumOf { it.value }.toLong()

            RuleMetric.ACTIVITY_MINUTES -> clusters(data.sessions, target.group)
                .sumOf { it.activeMillisIn(data.range.fromMillis, data.range.toMillis) }

            RuleMetric.ACTIVITY_SESSIONS -> clusters(data.sessions, target.group)
                .count { it.startMillis in data.range }
                .toLong()

            RuleMetric.SCREEN_TIME, RuleMetric.CUSTOM_COUNT -> 0
        }

        /** Activities of [group] (null = any tracked activity), overlapping recordings merged. */
        fun clusters(sessions: List<ActivitySession>, group: ActivityGroup?): List<ActivityCluster> =
            ActivityCluster.of(sessions.filter { group == null || it.type in group.types })
    }
}
