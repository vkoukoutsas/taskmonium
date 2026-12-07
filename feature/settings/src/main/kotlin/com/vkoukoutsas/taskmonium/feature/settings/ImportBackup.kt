package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.ImportPreview
import com.vkoukoutsas.taskmonium.core.model.ImportSource
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** DATA-14: "Import backup", next to "Export backup". */
@Composable
internal fun ImportRow(enabled: Boolean, onImport: () -> Unit) {
    ListItem(
        content = { Text(stringResource(R.string.settings_import)) },
        supportingContent = { Text(stringResource(R.string.settings_import_summary)) },
        leadingContent = { Icon(Icons.Outlined.Unarchive, contentDescription = null) },
        modifier = Modifier.clickable(enabled = enabled, onClick = onImport),
    )
}

/** DATA-08 / DATA-09a: what the file holds and would add, and, for an unknown phone, whose it is. */
@Composable
internal fun ImportDialog(preview: ImportPreview, onConfirm: (ImportSource) -> Unit, onDismiss: () -> Unit) {
    var source by rememberSaveable(preview) { mutableStateOf(preview.knownSource ?: preview.suggestedSource) }
    val counts = preview.counts(source)
    val res = LocalResources.current
    val locale = currentLocale()
    val madeFormat = remember(locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_import_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(fileText(res, preview, madeFormat))
                if (preview.knownSource == null) {
                    SourceChoice(source, onChoose = { source = it })
                } else if (preview.knownSource == ImportSource.OTHER_PHONE) {
                    Text(stringResource(R.string.settings_import_other_phone), Modifier.padding(top = 12.dp))
                }
                Text(importPreviewText(res, counts, source), Modifier.padding(top = 12.dp))
            }
        },
        confirmButton = {
            if (!counts.addsNothing) {
                TextButton(onClick = { onConfirm(source) }) { Text(stringResource(R.string.settings_import_confirm)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(if (counts.addsNothing) R.string.settings_close else R.string.settings_cancel))
            }
        },
    )
}

@Composable
private fun SourceChoice(selected: ImportSource, onChoose: (ImportSource) -> Unit) {
    Column(Modifier.padding(top = 12.dp).selectableGroup()) {
        Text(stringResource(R.string.settings_import_where), style = MaterialTheme.typography.titleSmall)
        SourceOption(
            text = stringResource(R.string.settings_import_this_phone),
            selected = selected == ImportSource.THIS_PHONE,
            onClick = { onChoose(ImportSource.THIS_PHONE) },
        )
        SourceOption(
            text = stringResource(R.string.settings_import_another_phone),
            selected = selected == ImportSource.OTHER_PHONE,
            onClick = { onChoose(ImportSource.OTHER_PHONE) },
        )
    }
}

@Composable
private fun SourceOption(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text, Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp))
    }
}

private fun fileText(res: Resources, preview: ImportPreview, madeFormat: DateTimeFormatter): String {
    val made = Instant.ofEpochMilli(preview.exportedAtMillis).atZone(ZoneId.systemDefault()).format(madeFormat)
    val sessions = res.count(R.plurals.settings_sessions, preview.sessionsInFile)
    val first = preview.firstDay
    val last = preview.lastDay
    return if (first != null && last != null) {
        res.getString(R.string.settings_import_file_range, preview.sourceLabel, made, sessions, "$first", "$last")
    } else {
        res.getString(R.string.settings_import_file, preview.sourceLabel, made, sessions)
    }
}
