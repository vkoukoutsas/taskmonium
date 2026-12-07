package com.vkoukoutsas.taskmonium.feature.settings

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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.ImportCounts
import com.vkoukoutsas.taskmonium.core.model.ImportPreview
import com.vkoukoutsas.taskmonium.core.model.ImportSource
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** DATA-14: "Import backup", next to "Export backup". */
@Composable
internal fun ImportRow(enabled: Boolean, onImport: () -> Unit) {
    ListItem(
        content = { Text("Import backup") },
        supportingContent = {
            Text(
                "Adds what an exported backup holds and this phone doesn't: earlier history, categories, goals and " +
                    "the goal log. Nothing here is overwritten, and you see what will be added first.",
            )
        },
        leadingContent = { Icon(Icons.Outlined.Unarchive, contentDescription = null) },
        modifier = Modifier.clickable(enabled = enabled, onClick = onImport),
    )
}

/** DATA-08 / DATA-09a: what the file holds and would add, and, for an unknown phone, whose it is. */
@Composable
internal fun ImportDialog(preview: ImportPreview, onConfirm: (ImportSource) -> Unit, onDismiss: () -> Unit) {
    var source by rememberSaveable(preview) { mutableStateOf(preview.knownSource ?: preview.suggestedSource) }
    val counts = preview.counts(source)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import this backup?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(fileText(preview))
                if (preview.knownSource == null) {
                    SourceChoice(source, onChoose = { source = it })
                } else if (preview.knownSource == ImportSource.OTHER_PHONE) {
                    Text("This is another phone's backup.", Modifier.padding(top = 12.dp))
                }
                Text(importPreviewText(counts, source), Modifier.padding(top = 12.dp))
            }
        },
        confirmButton = {
            if (!counts.addsNothing) TextButton(onClick = { onConfirm(source) }) { Text("Import") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (counts.addsNothing) "Close" else "Cancel") }
        },
    )
}

@Composable
private fun SourceChoice(selected: ImportSource, onChoose: (ImportSource) -> Unit) {
    Column(Modifier.padding(top = 12.dp).selectableGroup()) {
        Text("Where was it made?", style = MaterialTheme.typography.titleSmall)
        SourceOption(
            text = "On this phone, before a reinstall or reset",
            selected = selected == ImportSource.THIS_PHONE,
            onClick = { onChoose(ImportSource.THIS_PHONE) },
        )
        SourceOption(
            text = "On another phone",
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

private fun fileText(preview: ImportPreview): String {
    val made = Instant.ofEpochMilli(preview.exportedAtMillis).atZone(ZoneId.systemDefault()).format(MADE)
    val first = preview.firstDay
    val last = preview.lastDay
    val days = if (first != null && last != null) ", $first to $last" else ""
    return "Exported from ${preview.sourceLabel} on $made: " +
        DataBackupViewModel.plural(preview.sessionsInFile, "session") + days + "."
}

/** The preview's list of what an import adds and keeps. */
internal fun importPreviewText(counts: ImportCounts, source: ImportSource): String {
    if (counts.addsNothing) return "Nothing new: everything in this file is already on this phone."
    val plural = DataBackupViewModel::plural
    val lines = buildList {
        val skipped = if (counts.sessionsSkipped > 0) " (${counts.sessionsSkipped} already here)" else ""
        add("Screen time: adds ${plural(counts.sessionsAdded, "session", "sessions")}$skipped")
        if (counts.sessionsRemoved > 0) {
            add("Replaces ${plural(counts.sessionsRemoved, "older session", "older sessions")} of that phone")
        }
        add("Categories: ${counts.categoriesAdded} new, ${counts.categoriesKept} kept as they are here")
        add("Goals: ${counts.goalsAdded} new, ${counts.goalsSkipped} already here")
        add("Goal log: ${plural(counts.entriesAdded, "entry", "entries")} new")
    }
    val note = when (source) {
        ImportSource.THIS_PHONE ->
            "Only days before your history here are added: Android's own log covers the rest."

        ImportSource.OTHER_PHONE ->
            "Another phone's screen time is kept apart: it is stored and included in your exports, but the " +
                "screens show this phone only for now."
    }
    return lines.joinToString("\n") + "\n\n" + note
}

private val MADE: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
