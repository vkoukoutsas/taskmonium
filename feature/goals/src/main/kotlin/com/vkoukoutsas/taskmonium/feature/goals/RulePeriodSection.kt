package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.shortDate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
/** Amount presets in minutes, by period. */
internal fun presetsFor(period: RulePeriod): List<Int> = when (period) {
    RulePeriod.Daily -> DAILY_PRESETS
    RulePeriod.Weekly, is RulePeriod.Custom -> WEEKLY_PRESETS
    RulePeriod.Monthly -> MONTHLY_PRESETS
}

private val DAILY_PRESETS = listOf(5, 15, 30, 60, 120, 180)
private val WEEKLY_PRESETS = listOf(60, 120, 300, 600, 900, 1200)
private val MONTHLY_PRESETS = listOf(300, 600, 1200, 1800, 2400, 3600)

/**
 * Every day, each week, each month, or custom dates (GOAL periods). A daily goal can stay low while a weekly or
 * monthly one asks for more in total, so a busy day can be made up later.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun PeriodSection(period: RulePeriod, showError: Boolean, onEvent: (RuleEditorEvent) -> Unit) {
    var pickDates by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Period")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                RulePeriod.Daily to "Every day",
                RulePeriod.Weekly to "Each week",
                RulePeriod.Monthly to "Each month",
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

                is RulePeriod.Custom -> "From ${shortDate(period.start)} to ${shortDate(period.end)}. " +
                    "Tap Dates to change them."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (showError) {
            Text(
                "Choose an end date after the start, within a year",
                color = MaterialTheme.colorScheme.error,
            )
        }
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

private fun LocalDate.utcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.utcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

private const val DEFAULT_CUSTOM_DAYS = 14
