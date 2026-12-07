package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.RuleResultRepository
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RepeatProgress
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.isSuccess
import com.vkoukoutsas.taskmonium.core.model.unitCopy
import com.vkoukoutsas.taskmonium.core.model.unitsOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.temporal.WeekFields
import javax.inject.Inject

/**
 * CMB-07: goals met on N days or weeks of their period ("8,000 steps on 5 days a week"). Each day or week is the goal
 * itself as a daily or weekly goal ([unitCopy]), measured by its area's own pipeline as of the end of that day or week:
 *  - days and weeks already final come from the stored results (GOAL-10, unit DAY or WEEK);
 *  - the others (the last two days, or all of them before the history is worked out) are evaluated live, each as of
 *    the end of its day or week; at most [LIVE_UNITS] of them, older ones without a result count as not met;
 *  - the current day or week is evaluated now and is [RepeatProgress.current].
 * A minimum goal's day counts when reached; an "at most" goal's day counts once it is over and was kept under.
 */
class EvaluateRepeatGoalsUseCase @Inject constructor(
    private val evaluateRules: EvaluateUsageRulesUseCase,
    private val evaluateFitnessRules: EvaluateFitnessRulesUseCase,
    private val evaluateCustomGoals: EvaluateCustomGoalsUseCase,
    private val results: RuleResultRepository,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun forRuleSet(set: RuleSet, clock: ClockSnapshot): Flow<List<RuleProgress>> {
        val repeating = set.rules.filter { it.repeat != null && !it.isArchived && !it.partOnly }
        if (repeating.isEmpty()) return flowOf(emptyList())
        val today = clock.today
        val plans = repeating.mapIndexed { index, rule -> plan(index, rule, set, today) }
        val stored = plans.map { plan ->
            val window = plan.window ?: return@map flowOf(emptyList())
            results.observe(plan.rule.uid, plan.resultUnit, window.withWeekBefore())
        }
        // A combined goal's copy needs its parts in the set; nothing else is evaluated.
        val partUids = repeating.flatMap { (it.target as? RuleTarget.Combined)?.partUids.orEmpty() }.toSet()
        val parts = set.rules.filter { it.uid in partUids }
        return combine(stored) { it.toList() }.distinctUntilChanged().flatMapLatest { storedLists ->
            val storedWindows = storedLists.map { list -> list.mapTo(HashSet()) { it.window } }
            val neededLive = plans.flatMapIndexed { i, plan ->
                plan.live.filter { unit -> unit.end == null || unit.window !in storedWindows[i] }
            }
            val live = neededLive.groupBy { it.end }.map { (end, units) ->
                val unitClock = if (end == null) clock else endOfDayClock(end, clock.zone)
                evaluateUnits(units.map { it.rule }, parts, set.weekFields, unitClock)
            }
            val liveFlow = if (live.isEmpty()) flowOf(emptyList()) else combine(live) { lists -> lists.flatMap { it } }
            liveFlow.map { liveList ->
                val liveById = liveList.associateBy { it.rule.id }
                plans.mapIndexed { i, plan -> progressOf(plan, storedLists[i], liveById, today) }
            }
        }
    }

    /** Everything of the unit copies' areas, combined goals with their parts only; never evaluates standalone parts. */
    private fun evaluateUnits(
        unitRules: List<UsageRule>,
        parts: List<UsageRule>,
        weekFields: WeekFields,
        clock: ClockSnapshot,
    ): Flow<List<RuleProgress>> {
        val unitSet = RuleSet(unitRules, weekFields)
        val combinedUnits = unitRules.filter { it.target is RuleTarget.Combined }
        val combinedFlow = if (combinedUnits.isEmpty()) {
            flowOf(emptyList())
        } else {
            val partUids = combinedUnits.flatMap { (it.target as RuleTarget.Combined).partUids }.toSet()
            val combinedSet = RuleSet(
                (combinedUnits + parts.filter { it.uid in partUids }).distinctBy { it.uid },
                weekFields,
            )
            EvaluateCombinedGoalsUseCase(evaluateRules, evaluateFitnessRules, evaluateCustomGoals)
                .forRuleSet(combinedSet, clock)
        }
        return combine(
            evaluateRules.forRuleSet(unitSet, clock),
            evaluateFitnessRules.forRuleSet(unitSet, clock),
            evaluateCustomGoals.forRuleSet(unitSet, clock),
            combinedFlow,
        ) { a, b, c, d -> a + b + c + d }
    }

    /** One day or week evaluated live: [end] = its last day once it is over, null for the current one. */
    data class LiveUnit(val rule: UsageRule, val window: DateWindow, val end: LocalDate?)

    data class Plan(
        val rule: UsageRule,
        val repeat: RuleRepeat,
        val window: DateWindow?,
        val units: List<DateWindow>,
        val live: List<LiveUnit>,
    ) {
        val resultUnit: ResultUnit get() = if (repeat.unit == RepeatUnit.DAY) ResultUnit.DAY else ResultUnit.WEEK
    }

    companion object {
        /** Past days or weeks without a stored result evaluated live at most; normally 1 or 2. */
        const val LIVE_UNITS = 7

        /** Unit copies' ids: far below combined parts' negative ids. */
        private const val LIVE_ID_BASE = -1_000_000L
        private const val LIVE_IDS_PER_RULE = 1_000L

        fun liveId(index: Int, position: Int): Long = LIVE_ID_BASE - index * LIVE_IDS_PER_RULE - position

        /** The goal's period now, its days or weeks, and which of them to evaluate live. */
        fun plan(index: Int, rule: UsageRule, set: RuleSet, today: LocalDate): Plan {
            val repeat = requireNotNull(rule.repeat)
            val window = rule.period.windowFor(today, set.weekFields)
            val units = window?.let { repeat.unitsOf(it, rule.activeDays, set.weekFields) }.orEmpty()
            val started = units.filter { !it.first.isAfter(today) }
            val current = started.lastOrNull()?.takeIf { !today.isAfter(it.last) }
            val past = started.filter { it != current }.takeLast(LIVE_UNITS)
            val copy = rule.unitCopy()
            val live = (past + listOfNotNull(current)).mapIndexed { position, unit ->
                LiveUnit(
                    rule = copy.copy(id = liveId(index, position)),
                    window = unit,
                    end = unit.last.takeIf { unit != current },
                )
            }
            return Plan(rule, repeat, window, units, live)
        }

        /**
         * The goal's progress: [stored] results of its days or weeks plus the live ones ([live] by id). A day or week
         * with both uses the stored result.
         */
        fun progressOf(
            plan: Plan,
            stored: List<RuleResult>,
            live: Map<Long, RuleProgress>,
            today: LocalDate,
        ): RuleProgress {
            val rule = plan.rule
            val storedByWindow = stored.associateBy { it.window }
            val liveByWindow = plan.live.mapNotNull { unit -> live[unit.rule.id]?.let { unit.window to it } }.toMap()
            val currentWindow = plan.live.firstOrNull { it.end == null }?.window
            val current = currentWindow?.let { liveByWindow[it] }
            val counts = plan.units.map { unit ->
                val result = storedByWindow[unit]
                val progress = liveByWindow[unit]
                when {
                    result != null ->
                        if (RuleRepeat.isSuccess(rule.type, result.status)) Outcome.DONE else Outcome.MISSED

                    unit.first.isAfter(today) -> Outcome.LEFT

                    progress == null -> Outcome.MISSED

                    unit == currentWindow -> currentUnit(rule.type, progress)

                    unitSucceeded(rule.type, progress) -> Outcome.DONE

                    else -> Outcome.MISSED
                }
            }
            val repeatProgress = RepeatProgress(
                unit = plan.repeat.unit,
                done = counts.count { it == Outcome.DONE },
                count = plan.repeat.count,
                left = counts.count { it == Outcome.LEFT },
                current = current?.let { it.copy(rule = rule.unitCopy()) },
            )
            return RuleProgress(
                rule = rule,
                used = current?.used ?: 0,
                status = statusOf(rule, repeatProgress, plan.window),
                window = plan.window,
                daysLeft = plan.window?.daysLeft(today) ?: 0,
                hasData = current?.hasData ?: true,
                repeat = repeatProgress,
            )
        }

        /** What one day or week does for the count. */
        private enum class Outcome { DONE, MISSED, LEFT }

        /** The current day or week: done once reached; still to come unless already over the cap or not running. */
        private fun currentUnit(type: RuleType, progress: RuleProgress): Outcome = when {
            type == RuleType.MIN_GOAL && progress.status == RuleStatus.REACHED -> Outcome.DONE
            progress.status == RuleStatus.NOT_ACTIVE_TODAY || progress.status == RuleStatus.EXCEEDED -> Outcome.MISSED
            else -> Outcome.LEFT
        }

        /** A day or week that is over: reached (minimum goals), or measured and kept under (others). */
        private fun unitSucceeded(type: RuleType, progress: RuleProgress): Boolean = when {
            type == RuleType.MIN_GOAL -> progress.status == RuleStatus.REACHED
            !progress.hasData || progress.status == RuleStatus.NOT_ACTIVE_TODAY -> false
            else -> progress.status != RuleStatus.EXCEEDED && progress.status != RuleStatus.PAUSED
        }

        private fun statusOf(rule: UsageRule, repeat: RepeatProgress, window: DateWindow?): RuleStatus = when {
            !rule.enabled -> RuleStatus.PAUSED
            window == null -> RuleStatus.NOT_ACTIVE_TODAY
            rule.type == RuleType.MIN_GOAL -> if (repeat.isMet) RuleStatus.REACHED else RuleStatus.ON_TRACK
            !repeat.isPossible -> RuleStatus.EXCEEDED
            else -> RuleStatus.ON_TRACK
        }
    }
}
