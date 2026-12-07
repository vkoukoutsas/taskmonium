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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.shortDate
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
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
    today: LocalDate? = null,
) {
    var pickDates by rememberSaveable { mutableStateOf(false) }
    var pickDue by rememberSaveable { mutableStateOf(false) }
    var pickDay by rememberSaveable { mutableStateOf(false) }
    val currentToday = today ?: remember { LocalDate.now() }
    val locale = currentLocale()
    val dated = (period as? RulePeriod.Once)?.takeIf { allowDated }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.goals_period_section), inset = false)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (allowDated) {
                FilterChip(
                    selected = dated != null && dated.start == currentToday,
                    onClick = { onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Once(currentToday, currentToday))) },
                    label = { Text(stringResource(R.string.goals_period_today_only)) },
                )
                FilterChip(
                    selected = dated != null && dated.start != currentToday,
                    onClick = { pickDay = true },
                    label = { Text(stringResource(R.string.goals_period_on_a_day)) },
                )
            }
            if (allowOnce) {
                FilterChip(
                    selected = period is RulePeriod.Once,
                    onClick = {
                        if (period !is RulePeriod.Once) {
                            onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Once(currentToday)))
                        }
                    },
                    label = { Text(stringResource(R.string.goals_period_once)) },
                )
            }
            listOf(
                RulePeriod.Daily to R.string.goals_every_day,
                RulePeriod.Weekly to R.string.goals_period_each_week,
                RulePeriod.Monthly to R.string.goals_period_each_month,
                RulePeriod.Yearly to R.string.goals_period_each_year,
            ).forEach { (option, labelRes) ->
                FilterChip(
                    selected = period == option,
                    onClick = { onEvent(RuleEditorEvent.SetPeriod(option)) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
            FilterChip(
                selected = period is RulePeriod.Custom,
                onClick = { pickDates = true },
                label = { Text(stringResource(R.string.goals_period_dates)) },
            )
        }
        Text(
            when (period) {
                RulePeriod.Daily -> stringResource(R.string.goals_period_desc_daily)

                RulePeriod.Weekly -> stringResource(R.string.goals_period_desc_weekly)

                RulePeriod.Monthly -> stringResource(R.string.goals_period_desc_monthly)

                RulePeriod.Yearly -> stringResource(R.string.goals_period_desc_yearly)

                is RulePeriod.Custom -> stringResource(
                    R.string.goals_period_desc_custom,
                    shortDate(period.start, locale),
                    shortDate(period.end, locale),
                )

                is RulePeriod.Once -> when {
                    allowDated && period.start == currentToday ->
                        stringResource(R.string.goals_period_desc_today_only)

                    allowDated -> stringResource(
                        R.string.goals_period_desc_on_date,
                        shortDate(period.start, locale),
                    )

                    else -> period.due?.let {
                        stringResource(R.string.goals_period_desc_once_due, shortDate(it, locale))
                    } ?: stringResource(R.string.goals_period_desc_once)
                }
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (period is RulePeriod.Once && !allowDated) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { pickDue = true }) {
                    Text(
                        stringResource(
                            if (period.due == null) {
                                R.string.goals_period_add_due
                            } else {
                                R.string.goals_period_change_due
                            },
                        ),
                    )
                }
                if (period.due != null) {
                    TextButton(onClick = { onEvent(RuleEditorEvent.SetPeriod(period.copy(due = null))) }) {
                        Text(stringResource(R.string.goals_period_no_due))
                    }
                }
            }
        }
        if (showError) {
            Text(
                stringResource(
                    if (period is RulePeriod.Once) {
                        R.string.goals_period_error_due
                    } else {
                        R.string.goals_period_error_dates
                    },
                ),
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
    if (pickDue && period is RulePeriod.Once) {
        DueDateDialog(
            initial = period.due ?: currentToday,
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
            initial = dated?.start ?: currentToday.plusDays(1),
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
            today = currentToday,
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
    today: LocalDate,
    onPick: (LocalDate, LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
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
                Text(stringResource(R.string.goals_ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.goals_cancel)) } },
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
            TextButton(onClick = { picked?.let(onPick) }, enabled = picked != null) {
                Text(stringResource(R.string.goals_ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.goals_cancel)) } },
    ) {
        DatePicker(state = state)
    }
}

private fun LocalDate.utcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.utcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

private const val DEFAULT_CUSTOM_DAYS = 14
