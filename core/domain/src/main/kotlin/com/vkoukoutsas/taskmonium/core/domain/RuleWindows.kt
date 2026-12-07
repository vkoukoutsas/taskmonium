package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale

/** Evaluates an area's rules from the data of each current window. */
internal typealias WindowEvaluator<T> =
    (rules: List<UsageRule>, data: Map<DateWindow, T>, today: LocalDate, weekFields: WeekFields) -> List<RuleProgress>

/** All rules with the week setting they are evaluated under (ARCH-02). */
data class RuleSet(val rules: List<UsageRule>, val weekFields: WeekFields)

/**
 * ARCH-02: the one place that turns the rules and the week setting into a [RuleSet]. The locale is read here only, so
 * every area evaluates weekly rules with the same week.
 */
internal fun observeRuleSet(
    ruleRepository: UsageRuleRepository,
    userDataRepository: UserDataRepository,
): Flow<RuleSet> = combine(
    ruleRepository.observeRules(),
    userDataRepository.userPreferences.map { it.weekStart.weekFields(Locale.getDefault()) }.distinctUntilChanged(),
) { rules, weekFields -> RuleSet(rules, weekFields) }

/**
 * ARCH-02: the shared evaluation pipeline of every area. Picks the area's rules, opens one data flow per distinct
 * current window (all daily rules share today, all weekly ones this week) and evaluates them together.
 */
internal fun <T> RuleSet.evaluateWindows(
    clock: ClockSnapshot,
    select: (UsageRule) -> Boolean,
    observeWindow: (DateWindow) -> Flow<T>,
    evaluate: WindowEvaluator<T>,
): Flow<List<RuleProgress>> {
    val selected = rules.filter(select)
    val today = clock.today
    val windows = selected.mapNotNull { it.period.windowFor(today, weekFields) }.distinct()
    if (windows.isEmpty()) return flowOf(evaluate(selected, emptyMap(), today, weekFields))
    return combine(windows.map { window -> observeWindow(window).map { window to it } }) { pairs ->
        evaluate(selected, pairs.toMap(), today, weekFields)
    }
}

/** CMB-07: results are looked up by their window's start; a week ending in [this] may start up to 6 days before it. */
internal fun DateWindow.withWeekBefore(): DateWindow = DateWindow(first.minusDays(RulePeriod.DAYS_IN_WEEK - 1L), last)
