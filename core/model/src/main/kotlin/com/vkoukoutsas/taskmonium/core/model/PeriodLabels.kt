package com.vkoukoutsas.taskmonium.core.model

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/*
 * Human-readable period titles. Pure java.time so they are unit-testable on the JVM.
 * TODO(I18N-01): move the English words ("Week", "Today", ...) to string resources when translations are added.
 */

/** "Today", "Yesterday", "30 Nov 2026", "Week 48 · 23–29 Nov 2026", "September 2026", "2026", "Last 24 hours". */
fun UsagePeriod.title(today: LocalDate, locale: Locale): String = when (this) {
    is UsagePeriod.Rolling -> "Last $hours hours"

    UsagePeriod.Last7Days -> "Last 7 days"

    is UsagePeriod.Day -> when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    }

    is UsagePeriod.Week -> "Week $weekNumber · ${dateSpan(firstDay, lastDay, locale)}"

    is UsagePeriod.Month -> month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))

    is UsagePeriod.Year -> year.toString()
}

/** Short form used in pickers and comparisons: "Week 48, 2026" (the week-based year), otherwise like [title]. */
fun UsagePeriod.shortTitle(today: LocalDate, locale: Locale): String = when (this) {
    is UsagePeriod.Week -> "Week $weekNumber, $weekBasedYear"
    else -> title(today, locale)
}

/** What "the previous period" is called in "−12 % vs last week". */
fun PeriodKind.previousLabel(): String = when (this) {
    PeriodKind.LAST_24H -> "previous 24 h"
    PeriodKind.LAST_48H -> "previous 48 h"
    PeriodKind.LAST_7_DAYS -> "previous 7 days"
    PeriodKind.DAY -> "previous day"
    PeriodKind.WEEK -> "previous week"
    PeriodKind.MONTH -> "previous month"
    PeriodKind.YEAR -> "previous year"
}

/** Selector chip text. */
val PeriodKind.chipLabel: String
    get() = when (this) {
        PeriodKind.LAST_24H -> "24h"
        PeriodKind.LAST_48H -> "48h"
        PeriodKind.LAST_7_DAYS -> "7d"
        PeriodKind.DAY -> "Day"
        PeriodKind.WEEK -> "Week"
        PeriodKind.MONTH -> "Month"
        PeriodKind.YEAR -> "Year"
    }

/** "23–29 Nov 2026", "30 Nov – 6 Dec 2026", "29 Dec 2025 – 4 Jan 2026". */
fun dateSpan(first: LocalDate, last: LocalDate, locale: Locale): String {
    val full = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
    return when {
        first.year != last.year -> "${first.format(full)} – ${last.format(full)}"

        first.month != last.month -> "${first.format(
            DateTimeFormatter.ofPattern("d MMM", locale),
        )} – ${last.format(full)}"

        else -> "${first.dayOfMonth}–${last.format(full)}"
    }
}
