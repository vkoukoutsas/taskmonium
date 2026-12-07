package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.shortDate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
/** Amount presets in minutes, by period. */
internal fun presetsFor(period: RulePeriod): List<Int> = when (period) {
    RulePeriod.Daily -> DAILY_PRESETS
    RulePeriod.Weekly, is RulePeriod.Custom, is RulePeriod.Once -> WEEKLY_PRESETS
    RulePeriod.Monthly -> MONTHLY_PRESETS
    RulePeriod.Yearly -> YEARLY_PRESETS
}

private val DAILY_PRESETS = listOf(5, 15, 30, 60, 120, 180)
private val WEEKLY_PRESETS = listOf(60, 120, 300, 600, 900, 1200)
private val MONTHLY_PRESETS = listOf(300, 600, 1200, 1800, 2400, 3600)
private val YEARLY_PRESETS = listOf(3000, 6000, 12000, 24000, 36000)

/**
 * Every day, each week, each month, or custom dates (GOAL periods). A daily goal can stay low while a weekly or
 * monthly one asks for more in total, so a busy day can be made up later. Custom goals ([allowOnce]) can also be
 * done once, with an optional due day (CUS-05). Combined goals ([allowDated], CMB-02) can be for today only or for one
 * chosen day: [RulePeriod.Once] with start = due.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod")
internal fun PeriodSection(
    period: RulePeriod,
    showError: Boolean,
    onEvent: (RuleEditorEvent) -> Unit,
    allowOnce: Boolean = false,
    allowDated: Boolean = false,
) {
    var pickDates by rememberSaveable { mutableStateOf(false) }
    var pickDue by rememberSaveable { mutableStateOf(false) }
    var pickDay by rememberSaveable { mutableStateOf(false) }
    val today = LocalDate.now()
    val dated = (period as? RulePeriod.Once)?.takeIf { allowDated }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("How often", inset = false)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (allowDated) {
                FilterChip(
                    selected = dated != null && dated.start == today,
                    onClick = { onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Once(today, today))) },
                    label = { Text("Today only") },
                )
                FilterChip(
                    selected = dated != null && dated.start != today,
                    onClick = { pickDay = true },
                    label = { Text("On a day") },
                )
            }
            if (allowOnce) {
                FilterChip(
                    selected = period is RulePeriod.Once,
                    onClick = {
                        if (period !is RulePeriod.Once) {
                            onEvent(
                                RuleEditorEvent.SetPeriod(RulePeriod.Once(LocalDate.now())),
                            )
                        }
                    },
                    label = { Text("Once") },
                )
            }
            listOf(
                RulePeriod.Daily to "Every day",
                RulePeriod.Weekly to "Each week",
                RulePeriod.Monthly to "Each month",
                RulePeriod.Yearly to "Each year",
            )
                .forEach { (option, label) ->
                    FilterChip(
                        selected = period == option,
                        onClick = { onEvent(RuleEditorEvent.SetPeriod(option)) },
                        label = { Text(label) },
                    )
                }
            FilterChip(
                selected = period is RulePeriod.Custom,
                onClick = { pickDates = true },
                label = { Text("Dates") },
            )
        }
        Text(
            when (period) {
                RulePeriod.Daily -> "Counts each day on its own."

                RulePeriod.Weekly ->
                    "Counts the whole week, so a busy day can be made up later. Weeks follow " +
                        "the week setting."

                RulePeriod.Monthly -> "Counts the whole calendar month."

                RulePeriod.Yearly -> "Counts the whole calendar year."

                is RulePeriod.Custom -> "From ${shortDate(period.start)} to ${shortDate(period.end)}. " +
                    "Tap Dates to change them."

                is RulePeriod.Once -> when {
                    allowDated && period.start == today -> "Only today."

                    allowDated -> "Only on ${shortDate(period.start)}."

                    else -> period.due?.let { "Done once, by ${shortDate(it)}. Overdue after that." }
                        ?: "Done once, whenever you get to it."
                }
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (period is RulePeriod.Once && !allowDated) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { pickDue = true }) {
                    Text(if (period.due == null) "Add a due date" else "Change due date")
                }
                if (period.due != null) {
                    TextButton(onClick = { onEvent(RuleEditorEvent.SetPeriod(period.copy(due = null))) }) {
                        Text("No due date")
                    }
                }
            }
        }
        if (showError) {
            Text(
                if (period is RulePeriod.Once) {
                    "Choose a due date on or after the start"
                } else {
                    "Choose an end date after the start, within a year"
                },
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
    if (pickDue && period is RulePeriod.Once) {
        DueDateDialog(
            initial = period.due ?: LocalDate.now(),
            onPick = { due ->
                // A due date before the start moves the start, so the goal stays valid.
                onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Once(minOf(period.start, due), due)))
                pickDue = false
            },
            onDismiss = { pickDue = false },
        )
    }
    if (pickDay) {
        DueDateDialog(
            initial = dated?.start ?: today.plusDays(1),
            onPick = { day ->
                onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Once(day, day)))
                pickDay = false
            },
            onDismiss = { pickDay = false },
        )
    }
    if (pickDates) {
        DateRangeDialog(
            initial = period as? RulePeriod.Custom,
            onPick = { start, end ->
                onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Custom(start, end)))
                pickDates = false
            },
            onDismiss = { pickDates = false },
        )
    }
}

/** Material date range picker; dates are local days (the picker works in UTC midnights). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRangeDialog(
    initial: RulePeriod.Custom?,
    onPick: (LocalDate, LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val today = LocalDate.now()
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = (initial?.start ?: today).utcMillis(),
        initialSelectedEndDateMillis = (initial?.end ?: today.plusDays(DEFAULT_CUSTOM_DAYS - 1L)).utcMillis(),
    )
    val start = state.selectedStartDateMillis?.utcDate()
    val end = state.selectedEndDateMillis?.utcDate()
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                if (start != null &&
                    end != null
                ) {
                    onPick(start, end)
                }
            }, enabled = start != null && end != null) {
                Text("OK")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DateRangePicker(state = state, modifier = Modifier.weight(1f))
    }
}

/** CUS-05: a one-off goal's due day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DueDateDialog(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.utcMillis())
    val picked = state.selectedDateMillis?.utcDate()
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { picked?.let(onPick) }, enabled = picked != null) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(state = state)
    }
}

private fun LocalDate.utcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.utcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

private const val DEFAULT_CUSTOM_DAYS = 14
