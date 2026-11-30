package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.dateSpan
import com.vkoukoutsas.taskmonium.core.model.shortTitle
import com.vkoukoutsas.taskmonium.core.model.title
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/**
 * Period picker (RANGE-07, replaces TODAY-04), opened by tapping the period title: a calendar for days, and lists of
 * weeks (number + date span), months and years for the others. Only periods between the first recorded day and
 * today are offered. Rolling windows have no picker ([onDismiss] is called right away).
 */
@Composable
fun PeriodPickerDialog(
    period: UsagePeriod,
    today: LocalDate,
    firstRecordedDay: LocalDate?,
    onSelect: (UsagePeriod) -> Unit,
    onDismiss: () -> Unit,
) {
    val first = minOf(firstRecordedDay ?: today, today)
    when (period) {
        is UsagePeriod.Day -> DayPicker(period.date, first, today, onSelect, onDismiss)

        is UsagePeriod.Week, is UsagePeriod.Month, is UsagePeriod.Year -> ListPicker(
            title = when (period) {
                is UsagePeriod.Week -> "Choose a week"
                is UsagePeriod.Month -> "Choose a month"
                else -> "Choose a year"
            },
            options = remember(period.kind, (period as? UsagePeriod.Week)?.weekFields, first, today) {
                pickerOptions(period, first, today)
            },
            selected = period,
            today = today,
            onSelect = onSelect,
            onDismiss = onDismiss,
        )

        else -> LaunchedEffect(Unit) { onDismiss() }
    }
}

/** Newest first: every week / month / year from the one containing today back to the one containing [first]. */
fun pickerOptions(period: UsagePeriod, first: LocalDate, today: LocalDate): List<UsagePeriod.CalendarPeriod> =
    when (period) {
        is UsagePeriod.Week -> generateSequence(UsagePeriod.Week.containing(today, period.weekFields)) { it.previous() }
            .takeWhile { !it.lastDay.isBefore(first) }
            .toList()

        is UsagePeriod.Month -> generateSequence(YearMonth.from(today)) { it.minusMonths(1) }
            .takeWhile { !it.isBefore(YearMonth.from(first)) }
            .map { UsagePeriod.Month(it) }
            .toList()

        is UsagePeriod.Year -> (today.year downTo first.year).map { UsagePeriod.Year(it) }

        else -> emptyList()
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(
    selected: LocalDate,
    first: LocalDate,
    today: LocalDate,
    onSelect: (UsagePeriod) -> Unit,
    onDismiss: () -> Unit,
) {
    // The Material date picker works in UTC midnights.
    val selectable = remember(first, today) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                val date = utcDate(utcTimeMillis)
                return !date.isBefore(first) && !date.isAfter(today)
            }

            override fun isSelectableYear(year: Int): Boolean = year in first.year..today.year
        }
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = selected.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        yearRange = first.year..today.year,
        selectableDates = selectable,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { state.selectedDateMillis?.let { onSelect(UsagePeriod.Day(utcDate(it))) } ?: onDismiss() },
            ) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(state = state)
    }
}

@Composable
private fun ListPicker(
    title: String,
    options: List<UsagePeriod.CalendarPeriod>,
    selected: UsagePeriod,
    today: LocalDate,
    onSelect: (UsagePeriod) -> Unit,
    onDismiss: () -> Unit,
) {
    val locale = currentLocale()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = options.indexOf(selected).coerceAtLeast(0))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(state = listState, modifier = Modifier.heightIn(max = 420.dp)) {
                items(options, key = { it.firstDay.toEpochDay() }) { option ->
                    val isSelected = option == selected
                    ListItem(
                        headlineContent = { Text(option.shortTitle(today, locale)) },
                        supportingContent = if (option is UsagePeriod.Week) {
                            { Text(dateSpan(option.firstDay, option.lastDay, locale)) }
                        } else if (option.isCurrent(today)) {
                            { Text("Current") }
                        } else {
                            null
                        },
                        trailingContent = if (isSelected) {
                            { Icon(Icons.Filled.Check, contentDescription = null) }
                        } else {
                            null
                        },
                        modifier = Modifier
                            .semantics { this.selected = isSelected }
                            .clickable(onClickLabel = "Show ${option.title(today, locale)}") { onSelect(option) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun utcDate(utcMillis: Long): LocalDate = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
