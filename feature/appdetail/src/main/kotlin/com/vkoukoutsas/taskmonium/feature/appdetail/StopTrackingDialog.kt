package com.vkoukoutsas.taskmonium.feature.appdetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * DNT-03 (ADR-0014): the two ways to stop tracking an app, Keep daily totals preselected, with what each deletes and
 * what stays outside Taskmonium. Confirming converts the app's data in one step.
 */
@Composable
internal fun StopTrackingDialog(appLabel: String, onConfirm: (keepTotals: Boolean) -> Unit, onDismiss: () -> Unit) {
    var keepTotals by rememberSaveable { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.appdetail_stop_title, appLabel)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Choice(
                    selected = keepTotals,
                    title = stringResource(R.string.appdetail_keep_totals),
                    text = stringResource(R.string.appdetail_keep_totals_text),
                    onSelect = { keepTotals = true },
                )
                Choice(
                    selected = !keepTotals,
                    title = stringResource(R.string.appdetail_erase),
                    text = stringResource(R.string.appdetail_erase_text),
                    onSelect = { keepTotals = false },
                )
                Text(
                    stringResource(R.string.appdetail_scope_text),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(keepTotals) }) {
                Text(stringResource(if (keepTotals) R.string.appdetail_keep_totals else R.string.appdetail_erase))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.appdetail_cancel)) } },
    )
}

@Composable
private fun Choice(selected: Boolean, title: String, text: String, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
