package com.vkoukoutsas.taskmonium.core.model

import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Platform-free text pieces shared by the UI (core:ui) and notifications (GOAL-06). */
object Durations {
    /**
     * "2h 05m", "45m", "<1m". Compact, fixed style used everywhere a duration is shown.
     * TODO(I18N-01): localized units via plurals/MeasureFormat when translations are added.
     */
    fun format(millis: Long): String {
        val totalMinutes = millis / MINUTE_MS
        val hours = totalMinutes / MINUTES_PER_HOUR
        val minutes = totalMinutes % MINUTES_PER_HOUR
        return when {
            millis <= 0 -> "0m"
            totalMinutes == 0L -> "<1m"
            hours == 0L -> "${minutes}m"
            else -> "${hours}h %02dm".format(minutes)
        }
    }

    private const val MINUTE_MS = 60_000L
    private const val MINUTES_PER_HOUR = 60
}

/** Amounts of any rule metric (FIT-12): "1h 05m", "8,412 steps", "3 rides". */
object Amounts {
    /** [value] in the metric's base unit: milliseconds for time, otherwise a count. */
    fun format(metric: RuleMetric, value: Long, group: ActivityGroup? = null, locale: Locale = Locale.getDefault()) =
        when (metric) {
            RuleMetric.SCREEN_TIME, RuleMetric.ACTIVITY_MINUTES -> Durations.format(value)
            RuleMetric.STEPS -> steps(value, locale)
            RuleMetric.ACTIVITY_SESSIONS -> sessions(value, group, locale)
            RuleMetric.CUSTOM_COUNT -> number(value, locale)
            RuleMetric.COMBINED -> "${number(value, locale)} %"
        }

    /** CUS-01: "1 time", "3 times" (done / not done), "8 glasses", "12" (an amount without a unit). */
    fun custom(value: Long, target: RuleTarget.Custom, locale: Locale = Locale.getDefault()): String {
        val unit = if (target.kind == CustomKind.CHECK) {
            if (value == 1L) "time" else "times"
        } else {
            target.unit?.trim()?.takeIf { it.isNotEmpty() }
        }
        return listOfNotNull(number(value, locale), unit).joinToString(" ")
    }

    fun steps(value: Long, locale: Locale = Locale.getDefault()): String =
        "${number(value, locale)} ${if (value == 1L) "step" else "steps"}"

    /** "1 ride", "3 walks", "2 activities". */
    fun sessions(value: Long, group: ActivityGroup?, locale: Locale = Locale.getDefault()): String {
        val (one, many) = when (group) {
            ActivityGroup.CYCLING -> "ride" to "rides"
            ActivityGroup.WALKING_HIKING -> "walk" to "walks"
            null -> "activity" to "activities"
        }
        return "${number(value, locale)} ${if (value == 1L) one else many}"
    }

    /** "8,412" with the locale's grouping. */
    fun number(value: Long, locale: Locale = Locale.getDefault()): String =
        NumberFormat.getIntegerInstance(locale).format(value)
}

/** [value] in this rule's unit: "45m", "8,412 steps", "2 rides". */
fun UsageRule.formatAmount(value: Long, locale: Locale = Locale.getDefault()): String = when (val t = target) {
    is RuleTarget.Custom -> Amounts.custom(value, t, locale)
    else -> Amounts.format(metric, value, (t as? RuleTarget.Fitness)?.group, locale)
}

/** "Steps", "Walking & hiking", "Cycling", "Any activity": how a fitness target is named. */
val RuleTarget.Fitness.displayName: String
    get() = when {
        metric == RuleMetric.STEPS -> "Steps"
        group != null -> group.label
        else -> "Any activity"
    }

/** "a day", "a week", "a month", "from 1 Dec to 14 Dec": what the amount is for. */
fun RulePeriod.amountSuffix(locale: Locale = Locale.getDefault()): String = when (this) {
    RulePeriod.Daily -> "a day"
    RulePeriod.Weekly -> "a week"
    RulePeriod.Monthly -> "a month"
    is RulePeriod.Custom -> "from ${shortDate(start, locale)} to ${shortDate(end, locale)}"
    is RulePeriod.Once -> due?.let { "by ${shortDate(it, locale)}" } ?: "in total"
}

/** "today", "this week", "this month", "by 14 Dec", "so far": the window a progress line talks about. */
fun RulePeriod.windowPhrase(locale: Locale = Locale.getDefault()): String = when (this) {
    RulePeriod.Daily -> "today"
    RulePeriod.Weekly -> "this week"
    RulePeriod.Monthly -> "this month"
    is RulePeriod.Custom -> "by ${shortDate(end, locale)}"
    is RulePeriod.Once -> due?.let { "by ${shortDate(it, locale)}" } ?: "so far"
}

/** "1 Dec": day and short month in [locale]. */
fun shortDate(date: LocalDate, locale: Locale = Locale.getDefault()): String =
    date.format(DateTimeFormatter.ofPattern("d MMM", locale))
