package com.vkoukoutsas.taskmonium.feature.goals

import android.text.format.DateFormat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.designsystem.component.SwitchListItem
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import com.vkoukoutsas.taskmonium.core.ui.labelRes
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * CUS-05: name and emoji (D9), "Done / not done" or "An amount" with its unit. Direction C: the aim (D6) and the "+"
 * step are in [CustomMoreOptions]; the emoji are one scrolling row.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomGoalSection(
    state: RuleEditorUiState.Editing,
    onEvent: (RuleEditorEvent) -> Unit,
    nameModifier: Modifier = Modifier,
    unitModifier: Modifier = Modifier,
) {
    val form = state.form
    val custom = form.custom ?: return
    val missingName = state.showProblems && RuleProblem.NO_NAME in state.problems
    Column(modifier = nameModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.goals_custom_section), inset = false)
        OutlinedTextField(
            value = form.name,
            onValueChange = { onEvent(RuleEditorEvent.SetName(it)) },
            label = { Text(stringResource(R.string.goals_name)) },
            placeholder = { Text(stringResource(R.string.goals_custom_name_placeholder)) },
            singleLine = true,
            isError = missingName,
            supportingText = if (missingName) ({ Text(stringResource(R.string.goals_custom_name_error)) }) else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().bringIntoViewOnFocus(),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = custom.icon == null,
                onClick = { onEvent(RuleEditorEvent.SetIcon(null)) },
                label = { Text(stringResource(R.string.goals_custom_no_icon)) },
            )
            ICONS.forEach { emoji ->
                FilterChip(
                    selected = custom.icon == emoji,
                    onClick = { onEvent(RuleEditorEvent.SetIcon(emoji)) },
                    label = { Text(emoji) },
                )
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.goals_custom_track_as), inset = false)
        ChoiceRow(
            listOf(
                CustomKind.CHECK to stringResource(R.string.goals_custom_check),
                CustomKind.AMOUNT to stringResource(R.string.goals_custom_amount),
            ),
            selected = custom.kind,
            onSelect = { onEvent(RuleEditorEvent.SetCustomKind(it)) },
        )
        if (custom.kind == CustomKind.AMOUNT) UnitFields(custom.unit, onEvent, unitModifier)
    }
}

/** Direction C: the folded part of a personal goal: "At least" or "At most" (never alerts, D6) and the "+" step. */
@Composable
internal fun CustomMoreOptions(form: RuleForm, onEvent: (RuleEditorEvent) -> Unit) {
    val custom = form.custom ?: return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.goals_section_aim), inset = false)
        ChoiceRow(
            listOf(RuleType.MIN_GOAL, RuleType.MAX_GOAL).map { it to stringResource(it.labelRes) },
            selected = form.type,
            onSelect = { onEvent(RuleEditorEvent.SetType(it)) },
        )
        if (form.type == RuleType.MAX_GOAL) Hint(stringResource(R.string.goals_custom_at_most_hint))
    }
    if (custom.kind == CustomKind.AMOUNT) StepField(custom.step, onEvent)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnitFields(unit: String?, onEvent: (RuleEditorEvent) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = unit.orEmpty(),
        onValueChange = { onEvent(RuleEditorEvent.SetUnit(it)) },
        label = { Text(stringResource(R.string.goals_custom_unit_label)) },
        placeholder = { Text(stringResource(R.string.goals_custom_unit_placeholder)) },
        singleLine = true,
        modifier = modifier.fillMaxWidth().bringIntoViewOnFocus(),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        UNIT_RES.forEach { suggestionRes ->
            val suggestion = stringResource(suggestionRes)
            FilterChip(
                selected = unit == suggestion,
                onClick = { onEvent(RuleEditorEvent.SetUnit(suggestion)) },
                label = { Text(suggestion) },
            )
        }
    }
}

@Composable
private fun StepField(step: Int, onEvent: (RuleEditorEvent) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.goals_custom_step_label), style = MaterialTheme.typography.bodyLarge)
        FilledTonalIconButton(onClick = { onEvent(RuleEditorEvent.SetStep(step - 1)) }, enabled = step > 1) {
            Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.goals_custom_step_smaller))
        }
        Text("$step", style = MaterialTheme.typography.titleLarge)
        FilledTonalIconButton(
            onClick = { onEvent(RuleEditorEvent.SetStep(step + 1)) },
            enabled = step < RuleTarget.Custom.MAX_STEP,
        ) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.goals_custom_step_bigger))
        }
    }
}

/** CUS-08 (D3): off, at the shared random time, or at a time of the user's choice. "At most" never reminds. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReminderSection(form: RuleForm, onEvent: (RuleEditorEvent) -> Unit) {
    var pickTime by rememberSaveable { mutableStateOf(false) }
    val minute = form.reminderMinute
    val canRemind = form.type == RuleType.MIN_GOAL
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val locale = currentLocale()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.goals_reminder_section), inset = false)
        SwitchListItem(
            title = stringResource(R.string.goals_reminder_switch),
            supportingText = stringResource(
                if (canRemind) R.string.goals_reminder_summary_on else R.string.goals_reminder_summary_off,
            ),
            checked = minute != null,
            enabled = canRemind,
            onCheckedChange = { on ->
                onEvent(RuleEditorEvent.SetReminder(if (on) UsageRule.REMINDER_ANY_TIME else null))
            },
        )
        if (minute != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = minute == UsageRule.REMINDER_ANY_TIME,
                    onClick = { onEvent(RuleEditorEvent.SetReminder(UsageRule.REMINDER_ANY_TIME)) },
                    label = {
                        Text(
                            stringResource(
                                R.string.goals_reminder_any_time,
                                clockText(ANY_TIME_FROM, is24Hour, locale),
                                clockText(ANY_TIME_UNTIL, is24Hour, locale),
                            ),
                        )
                    },
                )
                FilterChip(
                    selected = minute >= 0,
                    onClick = { pickTime = true },
                    label = {
                        Text(
                            if (minute >= 0) {
                                stringResource(R.string.goals_reminder_at, clockText(minute, is24Hour, locale))
                            } else {
                                stringResource(R.string.goals_reminder_pick_time)
                            },
                        )
                    },
                )
            }
            Hint(stringResource(R.string.goals_reminder_late_hint))
        }
    }
    if (pickTime) {
        ReminderTimeDialog(
            initialMinute = minute?.takeIf { it >= 0 } ?: DEFAULT_REMINDER_MINUTE,
            is24Hour = is24Hour,
            onPick = {
                onEvent(RuleEditorEvent.SetReminder(it))
                pickTime = false
            },
            onDismiss = { pickTime = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderTimeDialog(initialMinute: Int, is24Hour: Boolean, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(
        initialHour = initialMinute / MINUTES_PER_HOUR,
        initialMinute = initialMinute % MINUTES_PER_HOUR,
        is24Hour = is24Hour,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.goals_reminder_dialog_title)) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TimePicker(state = state)
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(state.hour * MINUTES_PER_HOUR + state.minute) }) {
                Text(stringResource(R.string.goals_ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.goals_cancel)) } },
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** UX-24: "08:00" or "8:00 AM", following the phone's 12/24-hour setting. */
internal fun clockText(minuteOfDay: Int, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String {
    val time = LocalTime.of(minuteOfDay / MINUTES_PER_HOUR, minuteOfDay % MINUTES_PER_HOUR)
    return time.format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", locale))
}

private const val MINUTES_PER_HOUR = 60

/** The shared "any time" reminder window (RuleNotificationPlanner REMINDER_FROM / REMINDER_UNTIL). */
private const val ANY_TIME_FROM = 10 * MINUTES_PER_HOUR + 30
private const val ANY_TIME_UNTIL = 18 * MINUTES_PER_HOUR + 30
private const val DEFAULT_REMINDER_MINUTE = 8 * MINUTES_PER_HOUR

private val ICONS = listOf(
    "💊", "💧", "📖", "🏃", "🧘", "🦷", "🥗",
    "😴", "📞", "💰", "🧹", "🌱", "✍️", "☕",
)
private val UNIT_RES = listOf(
    R.string.goals_unit_times,
    R.string.goals_unit_glasses,
    R.string.goals_unit_pages,
    R.string.goals_unit_minutes,
    R.string.goals_unit_km,
)
