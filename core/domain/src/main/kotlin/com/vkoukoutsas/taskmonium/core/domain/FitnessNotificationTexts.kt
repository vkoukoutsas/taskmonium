package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.Amounts
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.formatAmount
import com.vkoukoutsas.taskmonium.core.model.windowPhrase
import kotlin.random.Random

/**
 * FIT-14: texts of fitness reminders and "Goal reached". They say what Health Connect shows ("No walk in Health
 * Connect yet today"), never that the user did nothing: a watch may upload later.
 */
internal object FitnessNotificationTexts {
    /** Steps under this share of the goal read as "not started". */
    private const val LOW_STEPS_FRACTION = 0.1f

    /** Steps per minute of walking, for "about 40 minutes of walking". */
    private const val STEPS_PER_MINUTE = 100

    fun reminder(item: RuleProgressItem, random: Random): Pair<String, String> {
        val target = item.rule.target as RuleTarget.Fitness
        val motivation = RuleNotificationPlanner.IN_PROGRESS.random(random)
        return when (target.metric) {
            RuleMetric.STEPS -> steps(item, motivation)
            RuleMetric.ACTIVITY_SESSIONS -> sessions(item, target.group, motivation)
            else -> minutes(item, target.group, motivation)
        }
    }

    fun reached(item: RuleProgressItem): Pair<String, String> {
        val rule = item.rule
        val progress = item.progress
        val window = rule.period.windowPhrase()
        val title = "Goal reached: ${item.target.name}"
        val text = when (rule.metric) {
            RuleMetric.STEPS -> "${Amounts.steps(progress.used)} $window. Nice walk!"
            else -> "${rule.formatAmount(progress.used)} $window. Well done!"
        }
        return title to text
    }

    private fun steps(item: RuleProgressItem, motivation: String): Pair<String, String> {
        val progress = item.progress
        val rule = item.rule
        val goal = Amounts.steps(progress.targetAmount)
        val daily = rule.period == RulePeriod.Daily
        val window = rule.period.windowPhrase()
        return when {
            !progress.hasData ->
                "Time for a walk" to
                    "No steps in Health Connect yet $window. Your goal is $goal."

            progress.fraction < LOW_STEPS_FRACTION ->
                "Time for a walk" to
                    "Only ${Amounts.steps(progress.used)} so far $window. Your goal is $goal. $motivation"

            daily -> {
                val minutes = (progress.remaining / STEPS_PER_MINUTE).coerceAtLeast(1)
                "Steps: ${Amounts.number(progress.used)} of ${Amounts.number(progress.targetAmount)}" to
                    "${Amounts.steps(progress.remaining)} to go, about $minutes minutes of walking. $motivation"
            }

            else -> "Steps $window: ${Amounts.number(progress.used)} of ${Amounts.number(progress.targetAmount)}" to
                "${Amounts.steps(progress.remaining)} to go, ${RuleNotificationPlanner.pace(progress)}. $motivation"
        }
    }

    private fun minutes(item: RuleProgressItem, group: ActivityGroup?, motivation: String): Pair<String, String> {
        val progress = item.progress
        val rule = item.rule
        val window = rule.period.windowPhrase()
        val goal = rule.formatAmount(progress.targetAmount)
        val daily = rule.period == RulePeriod.Daily
        return when {
            progress.used <= 0 -> callToAction(group) to
                "No ${nothingYet(group)} in Health Connect yet $window. Your goal is $goal" +
                (if (daily) "." else ", ${RuleNotificationPlanner.pace(progress)}.")

            daily -> "${item.target.name}: ${rule.formatAmount(progress.used)} of $goal" to
                "Only ${rule.formatAmount(progress.remaining)} left to reach today's goal. $motivation"

            else -> "${item.target.name} $window: ${rule.formatAmount(progress.used)} of $goal" to
                "Only ${rule.formatAmount(progress.remaining)} left, ${RuleNotificationPlanner.pace(progress)}. " +
                motivation
        }
    }

    private fun sessions(item: RuleProgressItem, group: ActivityGroup?, motivation: String): Pair<String, String> {
        val progress = item.progress
        val rule = item.rule
        val window = rule.period.windowPhrase()
        val count = "${progress.used} of ${rule.formatAmount(progress.targetAmount)}"
        val left = progress.window?.let { progress.daysLeft } ?: 1
        val daysText = if (left > 1) "$left days left" else "today is the last day"
        val one = Amounts.sessions(1, group).removePrefix("1 ")
        return if (progress.used <= 0) {
            callToAction(group) to "No ${nothingYet(group)} in Health Connect yet $window. Goal: $count, $daysText."
        } else {
            "${item.target.name}: $count $window" to
                if (progress.remaining == 1L) {
                    "One more $one to go, $daysText. $motivation"
                } else {
                    "${rule.formatAmount(progress.remaining)} to go, $daysText. $motivation"
                }
        }
    }

    private fun callToAction(group: ActivityGroup?): String = when (group) {
        ActivityGroup.WALKING_HIKING -> "Time for a walk"
        ActivityGroup.CYCLING -> "Time for a ride"
        null -> "Time to move"
    }

    private fun nothingYet(group: ActivityGroup?): String = when (group) {
        ActivityGroup.WALKING_HIKING -> "walk or hike"
        ActivityGroup.CYCLING -> "ride"
        null -> "walk, hike or ride"
    }
}
