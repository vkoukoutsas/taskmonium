package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.GoalTotal
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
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

/**
 * CUS-04: custom goals against what the user logged by hand in each goal's current window. Same windows, weekdays and
 * statuses as the other rules; a one-off goal runs from its start until reached (overdue after its due day).
 * Archived goals are left out. Nothing logged is a real zero, so [RuleProgress.hasData] is always true.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EvaluateCustomGoalsUseCase @Inject constructor(
    private val entryRepository: GoalEntryRepository,
    private val ruleRepository: UsageRuleRepository,
    private val userDataRepository: UserDataRepository,
) {
    operator fun invoke(clock: ClockSnapshot): Flow<List<RuleProgress>> = combine(
        ruleRepository.observeRules().map { rules ->
            rules.filter { it.domain == TrackingDomain.CUSTOM && !it.isArchived }
        },
        userDataRepository.userPreferences.map { it.weekStart.weekFields(Locale.getDefault()) }.distinctUntilChanged(),
    ) { rules, weekFields -> rules to weekFields }
        .flatMapLatest { (rules, weekFields) ->
            val today = clock.today
            val windows = rules.mapNotNull { it.period.windowFor(today, weekFields) }.distinct()
            if (windows.isEmpty()) {
                flowOf(evaluate(rules, emptyMap(), today, weekFields))
            } else {
                combine(windows.map { window -> entryRepository.observeTotals(window).map { window to it } }) {
                    evaluate(rules, it.toMap(), today, weekFields)
                }
            }
        }

    companion object {
        fun evaluate(
            rules: List<UsageRule>,
            totalsByWindow: Map<DateWindow, Map<String, GoalTotal>>,
            today: LocalDate,
            weekFields: WeekFields = WeekFields.ISO,
        ): List<RuleProgress> = rules.map { rule ->
            val window = rule.period.windowFor(today, weekFields)
            val total = window?.let { totalsByWindow[it]?.get(rule.uid) }
            val used = total?.total ?: 0
            RuleProgress(
                rule = rule,
                used = used,
                status = EvaluateUsageRulesUseCase.status(rule, used, today, window),
                window = window,
                daysLeft = window?.daysLeft(today) ?: 0,
                lastEntryDay = total?.lastDay,
            )
        }
    }
}
