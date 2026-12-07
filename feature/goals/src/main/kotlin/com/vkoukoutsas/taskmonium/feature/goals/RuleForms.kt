package com.vkoukoutsas.taskmonium.feature.goals

import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import java.time.DayOfWeek

// FIT-13: form edits for fitness goals and the amount bounds of any rule.

/** The largest amount for [period]: the metric's daily maximum for every day of it. */
internal fun RuleForm.maxAmount(period: RulePeriod) = metric.maxPerDay * period.maxDays

// CMB-07: repeat counts.

/** A new period keeps the repeat count when it still fits (capped by what fits), else drops it. */
internal fun RuleForm.withPeriod(newPeriod: RulePeriod): RuleForm {
    val kept = repeat?.let { fitRepeat(it.unit, it.count, newPeriod, days) }
    val form = copy(period = newPeriod, repeat = kept)
    return form.copy(amount = amount.coerceAtMost(form.maxAmount(form.amountPeriod)))
}

/** [unit] null = "every time": the amount is for the whole period again. */
internal fun RuleForm.withRepeat(unit: RepeatUnit?, count: Int): RuleForm {
    val form = copy(repeat = unit?.let { fitRepeat(it, count, period, days) })
    if (form.repeat == null && unit != null) return this
    return form.copy(amount = amount.coerceAtMost(form.maxAmount(form.amountPeriod)))
}

/** Fewer days a week can lower the most days a repeat count allows. */
internal fun RuleForm.withDays(newDays: Set<DayOfWeek>): RuleForm =
    copy(days = newDays, repeat = repeat?.let { fitRepeat(it.unit, it.count, period, newDays) ?: it })

internal fun fitRepeat(unit: RepeatUnit, count: Int, period: RulePeriod, days: Set<DayOfWeek>): RuleRepeat? =
    RuleRepeat.maxCount(unit, period, days)?.let { RuleRepeat(unit, count.coerceIn(1, it)) }

/** Steps, or an activity group keeping the current measure (minutes unless sessions were chosen). */
internal fun RuleForm.selectFitness(choice: FitnessChoice): RuleForm {
    val current = target as? RuleTarget.Fitness
    val measure = current?.metric?.takeIf { it != RuleMetric.STEPS } ?: RuleMetric.ACTIVITY_MINUTES
    return withFitnessTarget(RuleTarget.Fitness(choice.metric ?: measure, choice.group))
}

// CUS-05: form edits for custom goals.

/** Changes the custom target; a form without one stays as it is. */
internal fun RuleForm.withCustom(change: RuleTarget.Custom.() -> RuleTarget.Custom): RuleForm =
    custom?.let { copy(target = it.change()) } ?: this

/** "Done / not done" asks for one time (no unit, no step); "An amount" starts at [DEFAULT_CUSTOM_AMOUNT]. */
internal fun RuleForm.withCustomKind(kind: CustomKind): RuleForm {
    val current = custom?.takeIf { it.kind != kind } ?: return this
    return when (kind) {
        CustomKind.CHECK -> copy(target = current.copy(kind = kind, unit = null, step = 1), amount = 1)
        CustomKind.AMOUNT -> copy(target = current.copy(kind = kind), amount = DEFAULT_CUSTOM_AMOUNT)
    }
}

/** Custom goals never alert (D6), and "At most" sends no reminder. */
internal fun RuleForm.withType(type: RuleType): RuleForm = when {
    custom == null -> copy(type = type)
    type == RuleType.LIMIT -> this
    type == RuleType.MAX_GOAL -> copy(type = type, reminderMinute = null)
    else -> copy(type = type)
}

internal const val DEFAULT_CUSTOM_AMOUNT = 8

/** A new metric starts at its usual amount for the period; the same metric keeps the amount. */
internal fun RuleForm.withFitnessTarget(newTarget: RuleTarget.Fitness): RuleForm =
    if (newTarget.metric == target?.metric) {
        copy(target = newTarget, type = RuleType.MIN_GOAL)
    } else {
        copy(
            target = newTarget,
            type = RuleType.MIN_GOAL,
            amount = AmountPresets.default(newTarget.metric, amountPeriod),
        )
    }
