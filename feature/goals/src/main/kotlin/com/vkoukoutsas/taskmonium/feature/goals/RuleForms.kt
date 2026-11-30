package com.vkoukoutsas.taskmonium.feature.goals

import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType

// FIT-13: form edits for fitness goals and the amount bounds of any rule.

/** The largest amount for [period]: the metric's daily maximum for every day of it. */
internal fun RuleForm.maxAmount(period: RulePeriod) = metric.maxPerDay * period.maxDays

/** Steps, or an activity group keeping the current measure (minutes unless sessions were chosen). */
internal fun RuleForm.selectFitness(choice: FitnessChoice): RuleForm {
    val current = target as? RuleTarget.Fitness
    val measure = current?.metric?.takeIf { it != RuleMetric.STEPS } ?: RuleMetric.ACTIVITY_MINUTES
    return withFitnessTarget(RuleTarget.Fitness(choice.metric ?: measure, choice.group))
}

/** A new metric starts at its usual amount for the period; the same metric keeps the amount. */
internal fun RuleForm.withFitnessTarget(newTarget: RuleTarget.Fitness): RuleForm =
    if (newTarget.metric == target?.metric) {
        copy(target = newTarget, type = RuleType.MIN_GOAL)
    } else {
        copy(target = newTarget, type = RuleType.MIN_GOAL, amount = AmountPresets.default(newTarget.metric, period))
    }
