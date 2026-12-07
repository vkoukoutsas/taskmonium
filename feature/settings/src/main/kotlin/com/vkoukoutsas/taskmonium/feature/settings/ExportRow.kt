package com.vkoukoutsas.taskmonium.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** DATA-01 / DATA-14: export in the open format (docs/EXPORT_FORMAT.md), with its progress while it runs. */
@Composable
internal fun ExportRow(progress: Float?, enabled: Boolean, onExport: () -> Unit) {
    ListItem(
        content = { Text("Export backup") },
        supportingContent = {
            Column {
                Text(
                    "Your screen time, apps, categories, goals and goal log as a zip of CSV and JSON files that " +
                        "a spreadsheet can open, and Import backup reads on this or another phone. Fitness data is " +
                        "not included yet.",
                )
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        },
        leadingContent = { Icon(Icons.Outlined.Archive, contentDescription = null) },
        modifier = Modifier.clickable(enabled = enabled, onClick = onExport),
    )
}
