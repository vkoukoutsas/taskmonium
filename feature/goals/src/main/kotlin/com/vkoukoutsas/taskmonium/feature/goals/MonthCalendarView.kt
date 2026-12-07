package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.DayMark
import com.vkoukoutsas.taskmonium.core.model.MonthCalendar
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * CUS-11 (A-STR-4): a daily goal's month, one dot per day (filled: reached, red: missed, outlined: not counted, none:
 * no result yet), with arrows between the months that have results.
 */
@Composable
internal fun MonthCalendarView(days: Map<LocalDate, DayMark>, modifier: Modifier = Modifier) {
    val first = YearMonth.from(days.keys.min())
    val last = YearMonth.from(days.keys.max())
    var shownText by rememberSaveable { mutableStateOf(last.toString()) }
    val shown = YearMonth.parse(shownText).coerceIn(first, last)
    val locale = currentLocale()
    val res = LocalResources.current
    val firstDay = WeekFields.of(locale).firstDayOfWeek
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { shownText = shown.minusMonths(1).toString() }, enabled = shown > first) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.goals_calendar_previous_month),
                )
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(monthTitle(shown, locale), style = MaterialTheme.typography.titleSmall)
                Text(monthSummary(res, shown, days), style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { shownText = shown.plusMonths(1).toString() }, enabled = shown < last) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.goals_calendar_next_month),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            for (i in 0 until DAYS_IN_WEEK) {
                Text(
                    firstDay.plus(i.toLong()).getDisplayName(TextStyle.NARROW, locale),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(vertical = 2.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
        MonthCalendar.weeks(shown, firstDay).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { date -> DayCell(res, date, date?.let(days::get), Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DayCell(res: Resources, date: LocalDate?, mark: DayMark?, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.aspectRatio(1f).padding(3.dp), contentAlignment = Alignment.Center) {
        if (date == null) return@Box
        val base = Modifier.fillMaxWidth().aspectRatio(1f)
        val dot = when (mark) {
            DayMark.REACHED -> base.background(colors.primary, CircleShape)
            DayMark.MISSED -> base.background(colors.error, CircleShape)
            DayMark.NOT_COUNTED -> base.border(1.dp, colors.outline, CircleShape)
            null -> base
        }
        val text = when (mark) {
            DayMark.REACHED -> colors.onPrimary
            DayMark.MISSED -> colors.onError
            else -> Color.Unspecified
        }
        Box(
            dot.semantics { contentDescription = dayDescription(res, date, mark) },
            contentAlignment = Alignment.Center,
        ) {
            Text("${date.dayOfMonth}", style = MaterialTheme.typography.labelSmall, color = text)
        }
    }
}

/** "December 2026". */
internal fun monthTitle(month: YearMonth, locale: Locale): String =
    month.month.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) } +
        " ${month.year}"

/** Localized [MonthCalendar.summary]: "12 of 20 days reached" or "Nothing counted this month". */
internal fun monthSummary(res: Resources, month: YearMonth, marks: Map<LocalDate, DayMark>): String {
    val own = marks.filterKeys { YearMonth.from(it) == month }.values
    val counted = own.count { it != DayMark.NOT_COUNTED }
    val reached = own.count { it == DayMark.REACHED }
    return if (counted == 0) {
        res.getString(R.string.goals_calendar_nothing_counted)
    } else {
        res.getQuantityString(R.plurals.goals_calendar_summary, counted, reached, counted)
    }
}

/** For TalkBack: "5: reached", "6: no result". */
internal fun dayDescription(res: Resources, date: LocalDate, mark: DayMark?): String = res.getString(
    R.string.goals_calendar_day_description,
    date.dayOfMonth,
    res.getString(
        when (mark) {
            DayMark.REACHED -> R.string.goals_calendar_reached
            DayMark.MISSED -> R.string.goals_calendar_missed
            DayMark.NOT_COUNTED -> R.string.goals_calendar_not_counted
            null -> R.string.goals_calendar_no_result
        },
    ),
)

private fun YearMonth.coerceIn(min: YearMonth, max: YearMonth): YearMonth = when {
    this < min -> min
    this > max -> max
    else -> this
}

private const val DAYS_IN_WEEK = 7
