package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.GoalTotal
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.unitCopy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import java.time.LocalDate
import java.time.temporal.WeekFields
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
    operator fun invoke(clock: ClockSnapshot): Flow<List<RuleProgress>> =
        observeRuleSet(ruleRepository, userDataRepository).flatMapLatest { forRuleSet(it, clock) }

    /**
     * REV-03: what a quick log adds to, for the Quick Settings tile and the reminder's action: every custom goal as
     * [invoke] evaluates it, but a repeat-count goal (CMB-07) as its current day or week ([unitCopy]: same id and uid,
     * daily or weekly, no repeat count), in the user's order. Parts made inside a combined goal are still included.
     */
    fun currentUnits(clock: ClockSnapshot): Flow<List<RuleProgress>> =
        observeRuleSet(ruleRepository, userDataRepository).flatMapLatest { set ->
            val units = set.rules.map { rule ->
                if (rule.domain == TrackingDomain.CUSTOM && rule.repeat != null) rule.unitCopy() else rule
            }
            forRuleSet(set.copy(rules = units), clock)
        }

    fun forRuleSet(set: RuleSet, clock: ClockSnapshot): Flow<List<RuleProgress>> = set.evaluateWindows(
        clock = clock,
        select = { it.domain == TrackingDomain.CUSTOM && !it.isArchived && it.repeat == null },
        observeWindow = { window -> entryRepository.observeTotals(window) },
        evaluate = ::evaluate,
    )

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
