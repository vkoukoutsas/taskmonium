package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import javax.inject.Inject

/**
 * CMB-04: combined goals, met when either part is met (C1). Each part is its own goal measured over the combined
 * goal's window with its own amount (C8): the part's rule is copied with the combined goal's period and weekdays and
 * evaluated by its area's own pipeline, so windows, weekdays, zone and statuses are the same as everywhere else.
 *  - progress shown is the measured part closest to done ([RuleProgress.closestPart]), in percent of its amount;
 *  - a part without data (Health Connect has nothing yet) is "not measured", never zero; the other part can still
 *    meet the goal;
 *  - a dated goal (CMB-02: today only or a chosen day, [RulePeriod.Once] with start = due) is measured on its days
 *    only; after them it is evaluated at the end of its last day, so it ends reached or missed.
 * The original goals are unaffected: they keep their own tiles and progress (C7).
 */
class EvaluateCombinedGoalsUseCase @Inject constructor(
    private val evaluateRules: EvaluateUsageRulesUseCase,
    private val evaluateFitnessRules: EvaluateFitnessRulesUseCase,
    private val evaluateCustomGoals: EvaluateCustomGoalsUseCase,
) {
    fun forRuleSet(set: RuleSet, clock: ClockSnapshot): Flow<List<RuleProgress>> {
        // CMB-07: repeat-count goals are evaluated by [EvaluateRepeatGoalsUseCase], one day or week at a time.
        val combined = set.rules.filter {
            it.target is RuleTarget.Combined && !it.isArchived && !it.partOnly && it.repeat == null
        }
        if (combined.isEmpty()) return flowOf(emptyList())
        val byUid = set.rules.associateBy { it.uid }
        // Running goals use the clock; dated goals whose days are over are measured as of the end of their last day.
        val groups = combined.withIndex().groupBy { (_, rule) -> endedOn(rule, clock.today) }
        val flows = groups.map { (endedDay, indexed) ->
            val groupClock = endedDay?.let { endOfDay(it, clock.zone) } ?: clock
            val parts = indexed.flatMap { (index, rule) -> measuredParts(index, rule, byUid) }
            partProgress(RuleSet(parts, set.weekFields), groupClock)
        }
        return combine(flows) { lists -> evaluate(combined, lists.flatMap { it }, clock.today, set.weekFields) }
    }

    private fun partProgress(parts: RuleSet, clock: ClockSnapshot): Flow<List<RuleProgress>> = combine(
        evaluateRules.forRuleSet(parts, clock),
        evaluateFitnessRules.forRuleSet(parts, clock),
        evaluateCustomGoals.forRuleSet(parts, clock),
    ) { screenTime, fitness, custom -> screenTime + fitness + custom }

    companion object {
        /**
         * [combined] goals with the progress of their measured parts ([measuredParts], matched by their ids), in the
         * goals' order.
         */
        fun evaluate(
            combined: List<UsageRule>,
            partProgress: List<RuleProgress>,
            today: LocalDate,
            weekFields: WeekFields = WeekFields.ISO,
        ): List<RuleProgress> {
            val byId = partProgress.associateBy { it.rule.id }
            return combined.mapIndexed { index, rule ->
                val partUids = (rule.target as? RuleTarget.Combined)?.partUids.orEmpty()
                val parts = partUids.indices.mapNotNull { byId[measuredId(index, it)] }
                progressOf(rule, parts, windowOf(rule, today, weekFields), today)
            }
        }

        /** One combined goal from its parts' progress. */
        fun progressOf(
            rule: UsageRule,
            parts: List<RuleProgress>,
            window: DateWindow?,
            today: LocalDate,
        ): RuleProgress {
            val met = parts.firstOrNull { it.status == RuleStatus.REACHED }
            val closest = met ?: parts.filter { it.hasData }.maxByOrNull { it.fraction }
            val target = rule.targetAmount
            val used = when {
                met != null -> target
                closest == null -> 0
                else -> (closest.fraction * target).toLong().coerceIn(0, target - 1)
            }
            return RuleProgress(
                rule = rule,
                used = used,
                status = status(rule, met != null, window, today),
                window = window,
                daysLeft = window?.daysLeft(today) ?: 0,
                hasData = met != null || parts.any { it.hasData },
                lastEntryDay = window?.let { minOf(today, it.last) }?.takeIf { rule.period is RulePeriod.Once },
                parts = parts,
            )
        }

        /** Paused, not running today, reached by either part, missed (a dated goal whose days are over), on track. */
        fun status(rule: UsageRule, met: Boolean, window: DateWindow?, today: LocalDate): RuleStatus = when {
            !rule.enabled -> RuleStatus.PAUSED
            window == null -> RuleStatus.NOT_ACTIVE_TODAY
            rule.period == RulePeriod.Daily && today.dayOfWeek !in rule.activeDays -> RuleStatus.NOT_ACTIVE_TODAY
            met -> RuleStatus.REACHED
            today.isAfter(window.last) -> RuleStatus.NOT_ACTIVE_TODAY
            else -> RuleStatus.ON_TRACK
        }

        /** The combined goal's window: a dated goal's days (also once they are over), otherwise its period's. */
        fun windowOf(rule: UsageRule, today: LocalDate, weekFields: WeekFields = WeekFields.ISO): DateWindow? =
            when (val period = rule.period) {
                is RulePeriod.Once -> if (today.isBefore(period.start)) {
                    null
                } else {
                    DateWindow(period.start, period.due ?: today)
                }

                else -> period.windowFor(today, weekFields)
            }

        /**
         * The parts of the combined goal at [index] as rules of their own areas, measured over its window (C8): its
         * period (a dated goal's days as custom dates) and weekdays, running even when the original is paused or
         * archived. Each gets the id [measuredId]. Missing parts and parts without a target are left out.
         */
        fun measuredParts(index: Int, rule: UsageRule, byUid: Map<String, UsageRule>): List<UsageRule> {
            val partUids = (rule.target as? RuleTarget.Combined)?.partUids.orEmpty()
            val period = when (val p = rule.period) {
                is RulePeriod.Once -> RulePeriod.Custom(p.start, p.due ?: p.start)
                else -> p
            }
            return partUids.mapIndexedNotNull { position, uid ->
                byUid[uid]
                    ?.takeIf { it.target !is RuleTarget.Combined && it.target != RuleTarget.NoTarget }
                    ?.copy(
                        id = measuredId(index, position),
                        period = period,
                        activeDays = rule.activeDays,
                        enabled = true,
                        archivedAt = null,
                        repeat = null,
                    )
            }
        }

        /** Negative, so a measured part never collides with a stored rule's id. */
        fun measuredId(index: Int, position: Int): Long = -(
            index.toLong() * RuleTarget.Combined.MAX_PARTS + position +
                1
            )

        /** The last day of a dated goal whose days are over; null while it runs or for other periods. */
        private fun endedOn(rule: UsageRule, today: LocalDate): LocalDate? =
            (rule.period as? RulePeriod.Once)?.let { it.due ?: it.start }?.takeIf { today.isAfter(it) }

        /** The last millisecond of [day]. */
        private fun endOfDay(day: LocalDate, zone: ZoneId): ClockSnapshot =
            ClockSnapshot(day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1, zone)
    }
}
