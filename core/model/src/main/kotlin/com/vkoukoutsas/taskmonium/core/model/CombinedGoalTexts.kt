package com.vkoukoutsas.taskmonium.core.model

import java.util.Locale

/** CMB-05: texts of combined goals, shared by the Goals tab and the reminder. */
object CombinedGoalTexts {
    /**
     * One part as it reads inside a combined goal: "5,000 steps", "a ride", "30m of cycling", "20m of Duolingo",
     * "Vitamin D", "Water: 8 glasses". [name] is the part's target name (app, category, goal name).
     */
    @Suppress("CyclomaticComplexMethod") // one phrase per area and metric
    fun part(rule: UsageRule, name: String, locale: Locale = Locale.getDefault()): String {
        val target = rule.target
        val amount = rule.formatAmount(rule.targetAmount, locale)
        return when {
            target is RuleTarget.Fitness && target.metric == RuleMetric.ACTIVITY_SESSIONS && rule.amount == 1 ->
                oneActivity(target.group)

            target is RuleTarget.Fitness && target.metric == RuleMetric.STEPS -> amount

            target is RuleTarget.Fitness && target.metric == RuleMetric.ACTIVITY_SESSIONS -> amount

            target is RuleTarget.Custom && target.kind == CustomKind.CHECK && rule.amount == 1 -> name

            target is RuleTarget.Custom -> "$name: $amount"

            rule.metric.isTime -> "$amount of ${if (target is RuleTarget.Fitness) name.lowercase(locale) else name}"

            else -> name
        }
    }

    /** "5,000 steps or a ride today", "30m of German or a walk this week", "… on 9 Dec". */
    fun goal(parts: List<String>, period: RulePeriod, locale: Locale = Locale.getDefault()): String {
        val window = when {
            period is RulePeriod.Once && period.due == period.start -> "on ${shortDate(period.start, locale)}"
            else -> period.windowPhrase(locale)
        }
        return "${parts.joinToString(" or ")} $window"
    }

    /** "a ride", "a walk", "an activity". */
    private fun oneActivity(group: ActivityGroup?): String = when (group) {
        ActivityGroup.CYCLING -> "a ride"
        ActivityGroup.WALKING_HIKING -> "a walk"
        null -> "an activity"
    }
}
