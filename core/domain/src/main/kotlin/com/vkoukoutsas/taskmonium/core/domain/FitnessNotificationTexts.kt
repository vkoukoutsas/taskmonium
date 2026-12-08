package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.Amounts
import com.vkoukoutsas.taskmonium.core.model.Msg
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.TextsHolder
import com.vkoukoutsas.taskmonium.core.model.formatAmount
import com.vkoukoutsas.taskmonium.core.model.text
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
        val motivation = RuleNotificationPlanner.motivation(random)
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
        val title = Msg.FIT_REACHED_TITLE.text(item.target.name)
        val text = when (rule.metric) {
            RuleMetric.STEPS -> Msg.FIT_REACHED_STEPS.text(Amounts.steps(progress.used), window)
            else -> Msg.FIT_REACHED_OTHER.text(rule.formatAmount(progress.used), window)
        }
        return title to text
    }

    private fun steps(item: RuleProgressItem, motivation: String): Pair<String, String> {
        val progress = item.progress
        val rule = item.rule
        val goal = Amounts.steps(progress.targetAmount)
        val daily = rule.period == RulePeriod.Daily
        val window = rule.period.windowPhrase()
        val used = Amounts.number(progress.used)
        val target = Amounts.number(progress.targetAmount)
        return when {
            !progress.hasData -> Msg.FIT_TIME_FOR_WALK.text() to Msg.FIT_STEPS_NO_DATA.text(window, goal)

            progress.fraction < LOW_STEPS_FRACTION -> Msg.FIT_TIME_FOR_WALK.text() to
                Msg.FIT_STEPS_LOW.text(Amounts.steps(progress.used), window, goal, motivation)

            daily -> {
                val minutes = (progress.remaining / STEPS_PER_MINUTE).coerceAtLeast(1)
                Msg.FIT_STEPS_DAILY_TITLE.text(used, target) to Msg.FIT_STEPS_DAILY_TEXT.text(
                    Amounts.steps(progress.remaining),
                    TextsHolder.current.minutes(minutes),
                    motivation,
                )
            }

            else -> Msg.FIT_STEPS_PERIOD_TITLE.text(window, used, target) to
                Msg.FIT_STEPS_PERIOD_TEXT.text(
                    Amounts.steps(progress.remaining),
                    RuleNotificationPlanner.pace(progress),
                    motivation,
                )
        }
    }

    private fun minutes(item: RuleProgressItem, group: ActivityGroup?, motivation: String): Pair<String, String> {
        val progress = item.progress
        val rule = item.rule
        val window = rule.period.windowPhrase()
        val goal = rule.formatAmount(progress.targetAmount)
        val daily = rule.period == RulePeriod.Daily
        return when {
            progress.used <= 0 -> callToAction(group) to if (daily) {
                Msg.FIT_NONE_DAILY.text(nothingYet(group), window, goal)
            } else {
                Msg.FIT_NONE_PERIOD.text(nothingYet(group), window, goal, RuleNotificationPlanner.pace(progress))
            }

            daily -> Msg.IN_PROGRESS_DAILY_TITLE.text(item.target.name, rule.formatAmount(progress.used), goal) to
                Msg.IN_PROGRESS_DAILY_TEXT.text(rule.formatAmount(progress.remaining), motivation)

            else -> Msg.IN_PROGRESS_PERIOD_TITLE.text(
                item.target.name,
                window,
                rule.formatAmount(progress.used),
                goal,
            ) to
                Msg.IN_PROGRESS_PERIOD_TEXT.text(
                    rule.formatAmount(progress.remaining),
                    RuleNotificationPlanner.pace(progress),
                    motivation,
                )
        }
    }

    private fun sessions(item: RuleProgressItem, group: ActivityGroup?, motivation: String): Pair<String, String> {
        val progress = item.progress
        val rule = item.rule
        val window = rule.period.windowPhrase()
        val count = TextsHolder.current.amountOf("${progress.used}", rule.formatAmount(progress.targetAmount))
        val left = progress.window?.let { progress.daysLeft } ?: 1
        val daysText = if (left > 1) Msg.DAYS_LEFT.text(TextsHolder.current.days(left)) else Msg.LAST_DAY.text()
        val one = Amounts.sessions(1, group).removePrefix("1 ")
        return if (progress.used <= 0) {
            callToAction(group) to Msg.FIT_SESSIONS_NONE.text(nothingYet(group), window, count, daysText)
        } else {
            Msg.FIT_SESSIONS_TITLE.text(item.target.name, count, window) to
                if (progress.remaining == 1L) {
                    Msg.FIT_ONE_MORE.text(one, daysText, motivation)
                } else {
                    Msg.FIT_SESSIONS_TO_GO.text(rule.formatAmount(progress.remaining), daysText, motivation)
                }
        }
    }

    private fun callToAction(group: ActivityGroup?): String = when (group) {
        ActivityGroup.WALKING_HIKING -> Msg.FIT_TIME_FOR_WALK
        ActivityGroup.CYCLING -> Msg.FIT_TIME_FOR_RIDE
        null -> Msg.FIT_TIME_TO_MOVE
    }.text()

    private fun nothingYet(group: ActivityGroup?): String = when (group) {
        ActivityGroup.WALKING_HIKING -> Msg.FIT_NOTHING_WALK
        ActivityGroup.CYCLING -> Msg.FIT_NOTHING_RIDE
        null -> Msg.FIT_NOTHING_ANY
    }.text()
}
