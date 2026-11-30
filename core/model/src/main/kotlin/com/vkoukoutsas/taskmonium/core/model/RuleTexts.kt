package com.vkoukoutsas.taskmonium.core.model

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

/** "a day", "a week", "a month", "from 1 Dec to 14 Dec": what the amount is for. */
fun RulePeriod.amountSuffix(locale: Locale = Locale.getDefault()): String = when (this) {
    RulePeriod.Daily -> "a day"
    RulePeriod.Weekly -> "a week"
    RulePeriod.Monthly -> "a month"
    is RulePeriod.Custom -> "from ${shortDate(start, locale)} to ${shortDate(end, locale)}"
}

/** "today", "this week", "this month", "by 14 Dec": the window a progress line talks about. */
fun RulePeriod.windowPhrase(locale: Locale = Locale.getDefault()): String = when (this) {
    RulePeriod.Daily -> "today"
    RulePeriod.Weekly -> "this week"
    RulePeriod.Monthly -> "this month"
    is RulePeriod.Custom -> "by ${shortDate(end, locale)}"
}

/** "1 Dec": day and short month in [locale]. */
fun shortDate(date: LocalDate, locale: Locale = Locale.getDefault()): String =
    date.format(DateTimeFormatter.ofPattern("d MMM", locale))
