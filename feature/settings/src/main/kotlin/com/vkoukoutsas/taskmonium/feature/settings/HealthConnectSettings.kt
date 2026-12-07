package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
import androidx.annotation.StringRes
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.component.SwitchListItem
import com.vkoukoutsas.taskmonium.core.designsystem.theme.UsageColors
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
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
    today: LocalDate? = null,
) {
    val context = LocalContext.current
    var confirmDisconnect by rememberSaveable { mutableStateOf(false) }
    Column {
        SwitchListItem(
            title = stringResource(R.string.settings_show_fitness),
            supportingText = stringResource(R.string.settings_show_fitness_summary),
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
                stringResource(R.string.settings_past_data),
                stringResource(
                    if (permissions.history) R.string.settings_past_data_on else R.string.settings_past_data_off,
                ),
                onClick = onConnect,
            )
        }
        if (permissions.backgroundAvailable) {
            Row(
                stringResource(R.string.settings_background),
                stringResource(
                    if (permissions.background) R.string.settings_background_on else R.string.settings_background_off,
                ),
                onClick = onConnect,
            )
        }
        ImportRow(status, onReimport = { onEvent(SettingsEvent.ReimportHistory) }, today = today)
        Row(
            stringResource(R.string.settings_last_update),
            lastUpdateText(LocalResources.current, status),
            onClick = { onEvent(SettingsEvent.SyncFitness) },
            action = stringResource(R.string.settings_update_now),
        )
        if (status.connected) {
            Row(
                stringResource(R.string.settings_disconnect),
                stringResource(R.string.settings_disconnect_summary),
                onClick = { confirmDisconnect = true },
            )
        }
    }
    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text(stringResource(R.string.settings_disconnect_title)) },
            text = { Text(stringResource(R.string.settings_disconnect_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    onEvent(SettingsEvent.DisconnectHealthConnect)
                }) { Text(stringResource(R.string.settings_disconnect)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisconnect = false }) { Text(stringResource(R.string.settings_cancel)) }
            },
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
        content = { Text(stringResource(R.string.settings_delete_fitness)) },
        supportingContent = {
            Text(
                stringResource(
                    if (importing) R.string.settings_delete_fitness_wait else R.string.settings_delete_fitness_summary,
                ),
            )
        },
        modifier = Modifier.clickable(enabled = !importing) { confirm = true },
    )
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.settings_delete_fitness_title)) },
            text = { Text(stringResource(deleteFitnessMessage(status.connected))) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onDelete()
                }) { Text(stringResource(R.string.settings_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.settings_cancel)) }
            },
        )
    }
}

/** The confirmation text: what goes, what stays, and how to get it back. */
@StringRes
internal fun deleteFitnessMessage(connected: Boolean): Int =
    if (connected) R.string.settings_delete_fitness_body_connected else R.string.settings_delete_fitness_body

/** "10:42", with a note when the last try failed, or "Not yet". */
internal fun lastUpdateText(res: Resources, status: FitnessSyncStatus): String {
    val last = status.lastSyncAt ?: return res.getString(R.string.settings_not_yet)
    val time = formatTimeOfDay(last)
    return if (status.lastSyncFailed) res.getString(R.string.settings_last_update_failed, time) else time
}

@Composable
private fun StatusRow(status: FitnessSyncStatus, onConnect: () -> Unit, onOpenStore: () -> Unit) {
    val (text, action) = when {
        status.availability == HealthAvailability.NOT_INSTALLED -> R.string.settings_hc_not_installed to onOpenStore
        status.availability == HealthAvailability.UPDATE_REQUIRED -> R.string.settings_hc_update to onOpenStore
        status.availability == HealthAvailability.UNSUPPORTED -> R.string.settings_hc_unsupported to {}
        status.connected -> R.string.settings_connected to onConnect
        status.disconnectedAt != null -> R.string.settings_hc_disconnected to onConnect
        else -> R.string.settings_hc_not_connected to onConnect
    }
    ListItem(
        content = { Text(stringResource(R.string.settings_hc)) },
        supportingContent = { Text(stringResource(text)) },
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
private fun ImportRow(status: FitnessSyncStatus, onReimport: () -> Unit, today: LocalDate? = null) {
    val import = status.import
    val locale = currentLocale()
    val format = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    val currentToday = today ?: remember { LocalDate.now() }
    val res = LocalResources.current
    val text = when {
        import.running && import.pausedByRateLimit -> res.getString(R.string.settings_hc_import_paused)

        import.running ->
            import.importedBackTo
                ?.let { res.getString(R.string.settings_hc_importing_back, it.format(format)) }
                ?: res.getString(R.string.settings_hc_importing)

        import.done -> import.floor?.let { res.getString(R.string.settings_hc_imported_back, it.format(format)) }
            ?: res.getString(R.string.settings_hc_imported)

        else -> res.getString(R.string.settings_hc_not_imported)
    }
    ListItem(
        content = { Text(stringResource(R.string.settings_history)) },
        supportingContent = {
            Column {
                Text(text)
                if (import.running) {
                    val fraction = import.fraction(currentToday)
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
        trailingContent = {
            TextButton(onClick = onReimport, enabled = !import.running) {
                Text(stringResource(R.string.settings_reimport))
            }
        },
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
    val res = LocalResources.current
    Row(
        stringResource(R.string.settings_data_read),
        stringResource(R.string.settings_data_read_summary, dataReadSummary(res, status)),
        onClick = onManage,
        action = if (permissions.notAllowed.isNotEmpty()) stringResource(R.string.settings_allow_more) else null,
        onAction = onConnect,
    )
    healthGroupRows(res, status, counts).forEach { HealthGroupItem(it) }
    if (permissions.routesOffered) {
        Row(
            stringResource(R.string.settings_routes),
            stringResource(if (permissions.routes) R.string.settings_routes_on else R.string.settings_routes_off),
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
                contentDescription = stringResource(
                    if (expanded) R.string.settings_hide_types else R.string.settings_show_types,
                ),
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
