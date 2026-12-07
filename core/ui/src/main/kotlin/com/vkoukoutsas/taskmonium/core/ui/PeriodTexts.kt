package com.vkoukoutsas.taskmonium.core.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.dateSpan
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/*
 * I18N-01: period titles and labels in the resources' language (they were English in core:model's PeriodLabels).
 * Dates are formatted for the resources' locale.
 */

internal val Resources.locale: Locale get() = configuration.locales[0]

/** "Today", "Yesterday", "30 Nov 2026", "Week 48 · 23–29 Nov 2026", "September 2026", "2026", "Last 24 hours". */
fun periodTitle(res: Resources, period: UsagePeriod, today: LocalDate): String = when (period) {
    is UsagePeriod.Rolling -> res.getString(R.string.ui_period_last_hours, period.hours)

    UsagePeriod.Last7Days -> res.getString(R.string.ui_period_last_7_days)

    is UsagePeriod.Day -> when (period.date) {
        today -> res.getString(R.string.ui_period_today)
        today.minusDays(1) -> res.getString(R.string.ui_period_yesterday)
        else -> period.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(res.locale))
    }

    is UsagePeriod.Week -> res.getString(
        R.string.ui_period_week_title,
        period.weekNumber,
        dateSpan(period.firstDay, period.lastDay, res.locale),
    )

    is UsagePeriod.Month -> period.month.format(DateTimeFormatter.ofPattern("LLLL yyyy", res.locale))

    is UsagePeriod.Year -> period.year.toString()
}

/** Short form used in pickers: "Week 48, 2026" (the week-based year), otherwise like [periodTitle]. */
fun periodShortTitle(res: Resources, period: UsagePeriod, today: LocalDate): String = when (period) {
    is UsagePeriod.Week -> res.getString(R.string.ui_period_week_short, period.weekNumber, period.weekBasedYear)
    else -> periodTitle(res, period, today)
}

/** Selector chip text: 24h · 48h · 7d · Day · Week · Month · Year. */
@StringRes
fun chipLabelRes(kind: PeriodKind): Int = when (kind) {
    PeriodKind.LAST_24H -> R.string.ui_chip_24h
    PeriodKind.LAST_48H -> R.string.ui_chip_48h
    PeriodKind.LAST_7_DAYS -> R.string.ui_chip_7d
    PeriodKind.DAY -> R.string.ui_chip_day
    PeriodKind.WEEK -> R.string.ui_chip_week
    PeriodKind.MONTH -> R.string.ui_chip_month
    PeriodKind.YEAR -> R.string.ui_chip_year
}

/** What "the previous period" is called in "−12 % vs previous week". */
@StringRes
fun previousLabelRes(kind: PeriodKind): Int = when (kind) {
    PeriodKind.LAST_24H -> R.string.ui_previous_24h
    PeriodKind.LAST_48H -> R.string.ui_previous_48h
    PeriodKind.LAST_7_DAYS -> R.string.ui_previous_7_days
    PeriodKind.DAY -> R.string.ui_previous_day
    PeriodKind.WEEK -> R.string.ui_previous_week
    PeriodKind.MONTH -> R.string.ui_previous_month
    PeriodKind.YEAR -> R.string.ui_previous_year
}

/** "−12 % vs previous week", "+8 % per day vs previous 7 days". */
fun changeText(res: Resources, change: Double, kind: PeriodKind, perDay: Boolean): String = res.getString(
    if (perDay) R.string.ui_change_per_day_vs else R.string.ui_change_vs,
    formatChange(change),
    res.getString(previousLabelRes(kind)),
)

/** The spoken labels of a calendar period's ◀, ▶ and title (choose). Rolling windows have none. */
data class PeriodNavLabels(@StringRes val previous: Int, @StringRes val next: Int, @StringRes val choose: Int)

fun periodNavLabels(kind: PeriodKind): PeriodNavLabels? = when (kind) {
    PeriodKind.DAY -> PeriodNavLabels(R.string.ui_go_previous_day, R.string.ui_go_next_day, R.string.ui_choose_day)

    PeriodKind.WEEK -> PeriodNavLabels(R.string.ui_go_previous_week, R.string.ui_go_next_week, R.string.ui_choose_week)

    PeriodKind.MONTH ->
        PeriodNavLabels(R.string.ui_go_previous_month, R.string.ui_go_next_month, R.string.ui_choose_month)

    PeriodKind.YEAR -> PeriodNavLabels(R.string.ui_go_previous_year, R.string.ui_go_next_year, R.string.ui_choose_year)

    PeriodKind.LAST_24H, PeriodKind.LAST_48H, PeriodKind.LAST_7_DAYS -> null
}
