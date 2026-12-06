package com.vkoukoutsas.taskmonium.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.component.SwitchListItem
import com.vkoukoutsas.taskmonium.core.designsystem.theme.UsageColors
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import com.vkoukoutsas.taskmonium.core.ui.openHealthConnectInStore
import com.vkoukoutsas.taskmonium.core.ui.openHealthConnectSettings
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * FIT-11: Health Connect in Settings › Fitness & Health Connect (UX-19): status, what is allowed, past data and
 * background access, history import, last sync, "Show fitness" and Disconnect (imported data is kept), and Delete
 * fitness data (PROD-12 B). HCD-12: every offered Health Connect type by group, allowed or not, with its import state
 * and stored count. The "Goal reached" switch lives in Settings › Notifications.
 */
@Composable
internal fun HealthConnectSection(
    status: FitnessSyncStatus,
    counts: Map<HealthDataType, Int>,
    onEvent: (SettingsEvent) -> Unit,
    onConnect: () -> Unit,
) {
    val context = LocalContext.current
    var confirmDisconnect by rememberSaveable { mutableStateOf(false) }
    Column {
        SwitchListItem(
            title = "Show fitness",
            supportingText = "Steps, walks, hikes and rides from Health Connect, with their goals",
            checked = status.enabled,
            onCheckedChange = { onEvent(SettingsEvent.SetFitnessEnabled(it)) },
        )
        if (!status.enabled) return@Column
        StatusRow(status, onConnect, onOpenStore = { openHealthConnectInStore(context) })
        if (status.availability != HealthAvailability.AVAILABLE) return@Column
        val permissions = status.permissions
        HealthDataRows(status, counts, onConnect, onManage = { openHealthConnectSettings(context) })
        if (permissions.historyAvailable) {
            Row(
                "Past data",
                if (permissions.history) {
                    "Allowed: the whole history is imported"
                } else {
                    "Off: only about 30 days before connecting can be read. Tap to allow."
                },
                onClick = onConnect,
            )
        }
        if (permissions.backgroundAvailable) {
            Row(
                "Background",
                if (permissions.background) {
                    "Allowed: hourly updates and fitness reminders"
                } else {
                    "Off: updates only while the app is open, no fitness reminders. Tap to allow."
                },
                onClick = onConnect,
            )
        }
        ImportRow(status, onReimport = { onEvent(SettingsEvent.ReimportHistory) })
        Row(
            "Last update",
            status.lastSyncAt?.let {
                "${formatTimeOfDay(it)}${if (status.lastSyncFailed) " · last try failed" else ""}"
            }
                ?: "Not yet",
            onClick = { onEvent(SettingsEvent.SyncFitness) },
            action = "Update now",
        )
        if (status.connected) {
            Row(
                "Disconnect",
                "Stop reading Health Connect. Imported data stays in the app.",
                onClick = { confirmDisconnect = true },
            )
        }
    }
    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect Health Connect?") },
            text = {
                Text(
                    "Taskmonium stops reading Health Connect and its Health Connect permissions are removed. " +
                        "Everything imported so far stays in the app. Fitness goals keep their progress up to now.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    onEvent(SettingsEvent.DisconnectHealthConnect)
                }) { Text("Disconnect") }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancel") } },
        )
    }
    // Outside the column's early returns: imported data can be deleted even with fitness hidden or Health Connect gone.
    DeleteFitnessData(status, onDelete = { onEvent(SettingsEvent.DeleteFitnessData) })
}

/** PROD-12 B: deletes what was imported, after a confirmation. Not while an import is writing. */
@Composable
private fun DeleteFitnessData(status: FitnessSyncStatus, onDelete: () -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    val importing = status.import.running
    HorizontalDivider()
    ListItem(
        content = { Text("Delete fitness data") },
        supportingContent = {
            Text(
                if (importing) {
                    "Available when the history import has finished"
                } else {
                    "Remove everything imported from Health Connect"
                },
            )
        },
        modifier = Modifier.clickable(enabled = !importing) { confirm = true },
    )
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete fitness data?") },
            text = { Text(deleteFitnessMessage(status.connected)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onDelete()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

/** The confirmation text: what goes, what stays, and how to get it back. */
internal fun deleteFitnessMessage(connected: Boolean): String = buildString {
    append("Everything Taskmonium imported from Health Connect is deleted from this phone. ")
    append("Nothing in Health Connect changes. Screen time, goals and personal entries stay; fitness goals show no ")
    append("progress until data comes back. ")
    if (connected) {
        append("Taskmonium also disconnects from Health Connect, so nothing is read again. Connect again any time ")
        append("to import your history again.")
    } else {
        append("If you connect Health Connect again, your history is imported again.")
    }
}

@Composable
private fun StatusRow(status: FitnessSyncStatus, onConnect: () -> Unit, onOpenStore: () -> Unit) {
    val (text, action) = when {
        status.availability == HealthAvailability.NOT_INSTALLED -> "Not installed. Tap to get it." to onOpenStore
        status.availability == HealthAvailability.UPDATE_REQUIRED -> "Needs an update. Tap to update." to onOpenStore
        status.availability == HealthAvailability.UNSUPPORTED -> "Not available on this phone" to {}
        status.connected -> "Connected" to onConnect
        status.disconnectedAt != null -> "Disconnected. Tap to connect again; imported data was kept." to onConnect
        else -> "Not connected. Tap to connect." to onConnect
    }
    ListItem(
        content = { Text("Health Connect") },
        supportingContent = { Text(text) },
        leadingContent = {
            if (status.connected) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = UsageColors.OnTrack)
            } else {
                Icon(Icons.Filled.Error, contentDescription = null, tint = UsageColors.Warning)
            }
        },
        modifier = Modifier.clickable(onClick = action),
    )
}

@Composable
private fun ImportRow(status: FitnessSyncStatus, onReimport: () -> Unit) {
    val import = status.import
    val format = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    val text = when {
        import.running && import.pausedByRateLimit -> "Importing… paused by Health Connect, continues later"
        import.running -> "Importing" + (import.importedBackTo?.let { ", back to ${it.format(format)} so far" } ?: "…")
        import.done -> import.floor?.let { "Imported back to ${it.format(format)}" } ?: "Imported"
        else -> "Not imported yet"
    }
    ListItem(
        content = { Text("History") },
        supportingContent = {
            Column {
                Text(text)
                if (import.running) {
                    val fraction = import.fraction(LocalDate.now())
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            drawStopIndicator = {},
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                }
            }
        },
        trailingContent = { TextButton(onClick = onReimport, enabled = !import.running) { Text("Re-import") } },
    )
}

/**
 * HCD-12: what this build offers, by group, and routes; "Allow more" opens the dialog for what isn't allowed yet,
 * a tap on "Data read" opens Health Connect to change or revoke.
 */
@Composable
private fun HealthDataRows(
    status: FitnessSyncStatus,
    counts: Map<HealthDataType, Int>,
    onConnect: () -> Unit,
    onManage: () -> Unit,
) {
    val permissions = status.permissions
    Row(
        "Data read",
        dataReadSummary(status) + ". Tap to change in Health Connect.",
        onClick = onManage,
        action = if (permissions.notAllowed.isNotEmpty()) "Allow more" else null,
        onAction = onConnect,
    )
    healthGroupRows(status, counts).forEach { HealthGroupItem(it) }
    if (permissions.routesOffered) {
        Row(
            "Exercise routes",
            if (permissions.routes) {
                "Allowed: each workout's route is imported with it and is part of Android backup"
            } else {
                "Off: workouts are imported without their route. Tap to allow."
            },
            onClick = onConnect,
        )
    }
}

/** HCD-12: a group with its summary; tap to show each type's state. */
@Composable
private fun HealthGroupItem(row: HealthGroupRow) {
    var expanded by rememberSaveable(row.group) { mutableStateOf(false) }
    ListItem(
        content = { Text(row.title) },
        supportingContent = { Text(row.summary) },
        trailingContent = {
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) "Hide types" else "Show types",
            )
        },
        modifier = Modifier.clickable { expanded = !expanded },
    )
    if (expanded) {
        row.lines.forEach { line ->
            ListItem(
                content = { Text(line.name) },
                supportingContent = { Text(line.text) },
                modifier = Modifier.padding(start = 16.dp),
            )
        }
    }
}

@Composable
private fun Row(
    title: String,
    text: String,
    onClick: () -> Unit,
    action: String? = null,
    onAction: () -> Unit = onClick,
) {
    ListItem(
        content = { Text(title) },
        supportingContent = { Text(text) },
        trailingContent = {
            if (action != null) {
                TextButton(onClick = onAction) { Text(action) }
            } else {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
