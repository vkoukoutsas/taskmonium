package com.vkoukoutsas.taskmonium.feature.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.UsageRetention

/** DATA-02: how long screen-time history is kept. A shorter window is confirmed first, since it deletes. */
@Composable
internal fun RetentionRow(current: UsageRetention, onChange: (UsageRetention) -> Unit) {
    var pending by rememberSaveable { mutableStateOf<UsageRetention?>(null) }
    ListItem(content = { Text("Keep history") }, supportingContent = { Text(retentionSummary(current)) })
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        UsageRetention.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = current == option,
                onClick = { if (deletesMore(current, option)) pending = option else onChange(option) },
                shape = SegmentedButtonDefaults.itemShape(index, UsageRetention.entries.size),
            ) { Text(option.label) }
        }
    }
    pending?.let { option ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Keep ${option.label.lowercase()}?") },
            text = { Text(retentionWarning(option)) },
            confirmButton = {
                TextButton(onClick = {
                    onChange(option)
                    pending = null
                }) { Text("Delete older history") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}

internal fun retentionSummary(retention: UsageRetention): String = when (val days = retention.days) {
    null -> "Screen-time history is kept forever"
    else -> "Screen time older than $days days is deleted every hour. Goals, goal history and fitness stay."
}

internal fun retentionWarning(retention: UsageRetention): String =
    "Screen time older than ${retention.days} days is deleted from this phone within the hour and can't be " +
        "brought back, unless you restore a backup or export that has it. Goals, goal history and fitness stay."

/** True when [next] keeps fewer days than [current]. */
internal fun deletesMore(current: UsageRetention, next: UsageRetention): Boolean {
    val nextDays = next.days
    val currentDays = current.days
    return when {
        nextDays == null -> false
        currentDays == null -> true
        else -> nextDays < currentDays
    }
}
