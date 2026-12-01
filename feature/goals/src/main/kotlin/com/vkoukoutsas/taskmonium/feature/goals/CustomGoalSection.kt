package com.vkoukoutsas.taskmonium.feature.goals

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.ui.label
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** CUS-05: name and emoji (D9), "Done / not done" or "An amount" with its unit and "+" step, and the goal type (D6). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomGoalSection(state: RuleEditorUiState.Editing, onEvent: (RuleEditorEvent) -> Unit) {
    val form = state.form
    val custom = form.custom ?: return
    val missingName = state.showProblems && RuleProblem.NO_NAME in state.problems
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Goal")
        OutlinedTextField(
            value = form.name,
            onValueChange = { onEvent(RuleEditorEvent.SetName(it)) },
            label = { Text("Name") },
            placeholder = { Text("Take vitamin D") },
            singleLine = true,
            isError = missingName,
            supportingText = if (missingName) ({ Text("Give the goal a name") }) else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = custom.icon == null,
                onClick = { onEvent(RuleEditorEvent.SetIcon(null)) },
                label = { Text("No icon") },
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
        SectionTitle("Track it as")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(CustomKind.CHECK to "Done / not done", CustomKind.AMOUNT to "An amount").forEach { (kind, label) ->
                FilterChip(
                    selected = custom.kind == kind,
                    onClick = { onEvent(RuleEditorEvent.SetCustomKind(kind)) },
                    label = { Text(label) },
                )
            }
        }
        if (custom.kind == CustomKind.AMOUNT) {
            UnitFields(custom.unit, custom.step, onEvent)
        } else {
            Hint("Tick it off when it's done.")
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Type")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(RuleType.MIN_GOAL, RuleType.MAX_GOAL).forEach { option ->
                FilterChip(
                    selected = form.type == option,
                    onClick = { onEvent(RuleEditorEvent.SetType(option)) },
                    label = { Text(option.label) },
                )
            }
        }
        Hint(
            if (form.type == RuleType.MIN_GOAL) {
                "Something to do: reached at 100 %."
            } else {
                "Something to keep low, e.g. coffees: shown as progress, without reminders."
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnitFields(unit: String?, step: Int, onEvent: (RuleEditorEvent) -> Unit) {
    OutlinedTextField(
        value = unit.orEmpty(),
        onValueChange = { onEvent(RuleEditorEvent.SetUnit(it)) },
        label = { Text("Unit (optional)") },
        placeholder = { Text("glasses") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        UNITS.forEach { suggestion ->
            FilterChip(
                selected = unit == suggestion,
                onClick = { onEvent(RuleEditorEvent.SetUnit(suggestion)) },
                label = { Text(suggestion) },
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("The + button adds", style = MaterialTheme.typography.bodyLarge)
        FilledTonalIconButton(onClick = { onEvent(RuleEditorEvent.SetStep(step - 1)) }, enabled = step > 1) {
            Icon(Icons.Filled.Remove, contentDescription = "Smaller step")
        }
        Text("$step", style = MaterialTheme.typography.titleLarge)
        FilledTonalIconButton(onClick = { onEvent(RuleEditorEvent.SetStep(step + 1)) }) {
            Icon(Icons.Filled.Add, contentDescription = "Bigger step")
        }
    }
}

/** CUS-08 (D3): off, at the shared random time, or at a time of the user's choice. "Stay under" never reminds. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReminderSection(form: RuleForm, onEvent: (RuleEditorEvent) -> Unit) {
    var pickTime by rememberSaveable { mutableStateOf(false) }
    val minute = form.reminderMinute
    val canRemind = form.type == RuleType.MIN_GOAL
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Reminder")
        ListItem(
            content = { Text("Remind me") },
            supportingContent = {
                Text(if (canRemind) "Once a day while it isn't done" else "\"Stay under\" goals send no reminders")
            },
            trailingContent = { Switch(checked = minute != null, onCheckedChange = null, enabled = canRemind) },
            modifier = Modifier.selectable(
                selected = minute != null,
                enabled = canRemind,
                role = Role.Switch,
                onClick = {
                    onEvent(RuleEditorEvent.SetReminder(if (minute == null) UsageRule.REMINDER_ANY_TIME else null))
                },
            ),
        )
        if (minute != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = minute == UsageRule.REMINDER_ANY_TIME,
                    onClick = { onEvent(RuleEditorEvent.SetReminder(UsageRule.REMINDER_ANY_TIME)) },
                    label = {
                        Text("Any time ${clockText(ANY_TIME_FROM, is24Hour)}–${clockText(ANY_TIME_UNTIL, is24Hour)}")
                    },
                )
                FilterChip(
                    selected = minute >= 0,
                    onClick = { pickTime = true },
                    label = { Text(if (minute >= 0) "At ${clockText(minute, is24Hour)}" else "At a time…") },
                )
            }
            Hint("Reminders can arrive up to 15 minutes late.")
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
        title = { Text("Remind me at") },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = { onPick(state.hour * MINUTES_PER_HOUR + state.minute) }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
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

private val ICONS = listOf("💊", "💧", "📖", "🏃", "🧘", "🦷", "🥗", "😴", "📞", "💰", "🧹", "🌱", "✍️", "☕")
private val UNITS = listOf("times", "glasses", "pages", "minutes", "km")
