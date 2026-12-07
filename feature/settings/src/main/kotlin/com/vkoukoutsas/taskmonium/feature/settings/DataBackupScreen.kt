@file:Suppress("TooManyFunctions") // one small composable per section

package com.vkoukoutsas.taskmonium.feature.settings

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.AutoBackupStatus
import com.vkoukoutsas.taskmonium.core.model.BackupSummary
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopy
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopyKind
import com.vkoukoutsas.taskmonium.core.model.formatBytes
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.system.exitProcess

@Composable
internal fun DataBackupScreen(onBack: () -> Unit, viewModel: DataBackupViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val res = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is DataBackupEffect.Message ->
                    snackbar.showSnackbar(backupMessageText(res, effect.message), withDismissAction = true)

                DataBackupEffect.Restart -> restartApp(context)
            }
        }
    }
    // The copy a "Save" tap wants to write; kept across the picker (the activity may be recreated).
    var savingCopy by rememberSaveable { mutableStateOf<String?>(null) }
    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MIME)) { uri ->
        uri?.let { viewModel.onEvent(DataBackupEvent.BackUp(it)) }
    }
    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MIME)) { uri ->
        val name = savingCopy
        if (uri != null && name != null) viewModel.onEvent(DataBackupEvent.SaveCopy(name, uri))
        savingCopy = null
    }
    val createExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ZIP_MIME)) { uri ->
        uri?.let { viewModel.onEvent(DataBackupEvent.Export(it)) }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onEvent(DataBackupEvent.Check(it)) }
    }
    val openExport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onEvent(ImportEvent.Preview(it)) }
    }
    val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        tree?.let { viewModel.onEvent(DataBackupEvent.SetAutoBackupFolder(it)) }
    }
    DataBackupContent(
        uiState = uiState,
        onBack = onBack,
        onBackUp = { createBackup.launch(DataBackupViewModel.suggestedName()) },
        onExport = { createExport.launch(viewModel.suggestedExportName()) },
        onImport = { openExport.launch(IMPORT_MIMES) },
        onRestoreFile = { openBackup.launch(arrayOf("*/*")) },
        onChooseAutoFolder = { chooseFolder.launch(null) },
        onSaveCopy = { copy ->
            savingCopy = copy.name
            saveCopy.launch("taskmonium-${copy.name}")
        },
        onEvent = viewModel::onEvent,
        snackbar = snackbar,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DataBackupContent(
    uiState: DataBackupUiState,
    onBack: () -> Unit,
    onBackUp: () -> Unit,
    onRestoreFile: () -> Unit,
    onSaveCopy: (DatabaseCopy) -> Unit,
    onEvent: (DataBackupEvent) -> Unit,
    modifier: Modifier = Modifier,
    onExport: () -> Unit = {},
    onImport: () -> Unit = {},
    onChooseAutoFolder: () -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_data_backup)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (uiState.showsBusyBar) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
            uiState.copies.firstOrNull { it.kind == DatabaseCopyKind.DAMAGED }?.let { damaged ->
                item { DamagedNotice(damaged) }
            }
            // REV-24: two ways to keep data, kept apart: the exact database copy (.db) and the portable export (.zip).
            item { SectionHeader(stringResource(R.string.settings_backup_section)) }
            item { SectionNote(stringResource(R.string.settings_backup_section_note)) }
            item {
                ListItem(
                    content = { Text(stringResource(R.string.settings_back_up_now)) },
                    supportingContent = { Text(stringResource(R.string.settings_back_up_now_summary)) },
                    leadingContent = { Icon(Icons.Outlined.Backup, contentDescription = null) },
                    modifier = Modifier.clickable(enabled = !uiState.busy, onClick = onBackUp),
                )
            }
            item {
                AutoBackupRow(
                    status = uiState.autoBackup,
                    enabled = !uiState.busy,
                    onChoose = onChooseAutoFolder,
                    onTurnOff = { onEvent(DataBackupEvent.SetAutoBackupFolder(null)) },
                )
            }
            item {
                ListItem(
                    content = { Text(stringResource(R.string.settings_restore_backup)) },
                    supportingContent = { Text(stringResource(R.string.settings_restore_backup_summary)) },
                    leadingContent = { Icon(Icons.Outlined.Restore, contentDescription = null) },
                    modifier = Modifier.clickable(enabled = !uiState.busy, onClick = onRestoreFile),
                )
            }
            item {
                ListItem(
                    content = { Text(stringResource(R.string.settings_db_size)) },
                    supportingContent = {
                        val size = formatBytes(uiState.databaseSizeBytes)
                        Text(
                            if (uiState.nearCloudLimit) {
                                stringResource(R.string.settings_db_size_near_limit, size)
                            } else {
                                size
                            },
                        )
                    },
                )
            }
            item { HorizontalDivider() }
            item { SectionHeader(stringResource(R.string.settings_export_section)) }
            item { SectionNote(stringResource(R.string.settings_export_section_note)) }
            item { ExportRow(progress = uiState.exportProgress, enabled = !uiState.busy, onExport = onExport) }
            item { ImportRow(enabled = !uiState.busy, onImport = onImport) }
            item { HorizontalDivider() }
            item { SectionHeader(stringResource(R.string.settings_kept_here)) }
            item {
                Text(
                    stringResource(R.string.settings_kept_here_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (uiState.copies.isEmpty()) {
                item { ListItem(content = { Text(stringResource(R.string.settings_no_copies)) }) }
            }
            items(uiState.copies, key = { it.name }) { copy ->
                CopyRow(
                    copy = copy,
                    enabled = !uiState.busy,
                    onSave = { onSaveCopy(copy) },
                    onRestore = { onEvent(DataBackupEvent.CheckCopy(copy.name)) },
                )
            }
            item { HorizontalDivider() }
            item {
                DeleteAllDataRow(
                    enabled = !uiState.busy,
                    onClick = { onEvent(DataBackupEvent.RequestDeleteAllData) },
                )
            }
        }
        uiState.pendingRestore?.let { summary ->
            RestoreDialog(
                summary = summary,
                onConfirm = { onEvent(DataBackupEvent.ConfirmRestore) },
                onDismiss = { onEvent(DataBackupEvent.DismissRestore) },
            )
        }
        uiState.pendingImport?.let { preview ->
            ImportDialog(
                preview = preview,
                onConfirm = { onEvent(ImportEvent.Confirm(it)) },
                onDismiss = { onEvent(ImportEvent.Dismiss) },
            )
        }
        if (uiState.confirmingDeleteAll) {
            DeleteAllDataDialog(
                onConfirm = { onEvent(DataBackupEvent.ConfirmDeleteAllData) },
                onDismiss = { onEvent(DataBackupEvent.DismissDeleteAllData) },
            )
        }
    }
}

/** REV-24: one line under a section header saying what the section's file is for. */
@Composable
private fun SectionNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun DamagedNotice(copy: DatabaseCopy) {
    val timeFormat = rememberTimeFormatter()
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        ListItem(
            content = { Text(stringResource(R.string.settings_damaged_title)) },
            supportingContent = {
                Text(stringResource(R.string.settings_damaged_body, formatTime(copy.createdAtMillis, timeFormat)))
            },
            leadingContent = { Icon(Icons.Outlined.Warning, contentDescription = null) },
            colors = androidx.compose.material3.ListItemDefaults.colors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
            ),
        )
    }
}

/** D-2: the weekly copy to a folder; tap to choose (or change) the folder. */
@Composable
private fun AutoBackupRow(status: AutoBackupStatus, enabled: Boolean, onChoose: () -> Unit, onTurnOff: () -> Unit) {
    val timeFormat = rememberTimeFormatter()
    ListItem(
        content = { Text(stringResource(R.string.settings_auto_backup)) },
        supportingContent = {
            Text(autoBackupText(LocalResources.current, status) { formatTime(it, timeFormat) })
        },
        leadingContent = { Icon(Icons.Outlined.EventRepeat, contentDescription = null) },
        trailingContent = {
            if (status.enabled) {
                TextButton(onClick = onTurnOff, enabled = enabled) { Text(stringResource(R.string.settings_turn_off)) }
            }
        },
        modifier = Modifier.clickable(enabled = enabled, onClick = onChoose),
    )
}

@Composable
private fun CopyRow(copy: DatabaseCopy, enabled: Boolean, onSave: () -> Unit, onRestore: () -> Unit) {
    val timeFormat = rememberTimeFormatter()
    ListItem(
        content = { Text(copy.title(LocalResources.current)) },
        supportingContent = {
            Text("${formatTime(copy.createdAtMillis, timeFormat)} · ${formatBytes(copy.sizeBytes)}")
        },
        trailingContent = {
            Row {
                TextButton(onClick = onSave, enabled = enabled) { Text(stringResource(R.string.settings_save)) }
                if (copy.kind != DatabaseCopyKind.DAMAGED) {
                    TextButton(onClick = onRestore, enabled = enabled) {
                        Text(stringResource(R.string.settings_restore))
                    }
                }
            }
        },
    )
}

@Composable
private fun DeleteAllDataRow(enabled: Boolean, onClick: () -> Unit) {
    val error = MaterialTheme.colorScheme.error
    ListItem(
        content = { Text(stringResource(R.string.settings_delete_all), color = error) },
        supportingContent = { Text(stringResource(R.string.settings_delete_all_summary)) },
        leadingContent = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = error) },
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
    )
}

@Composable
private fun DeleteAllDataDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_delete_all_title)) },
        text = { Text(stringResource(R.string.settings_delete_all_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(R.string.settings_delete_all_confirm),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) }
        },
    )
}

@Composable
private fun RestoreDialog(summary: BackupSummary, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val dayFormat = rememberDayFormatter()
    val first = summary.firstDay
    val last = summary.lastDay
    val days = when {
        first == null -> stringResource(R.string.settings_restore_no_history)

        last == null || first == last ->
            stringResource(R.string.settings_restore_usage_day, first.format(dayFormat))

        else ->
            stringResource(R.string.settings_restore_usage_range, first.format(dayFormat), last.format(dayFormat))
    }
    val goalCount = summary.goalCount.toInt()
    val goals = pluralStringResource(R.plurals.settings_goals, goalCount, goalCount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_restore_title)) },
        text = { Text(stringResource(R.string.settings_restore_body, days, goals, formatBytes(summary.sizeBytes))) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.settings_restore)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
    )
}

private fun DatabaseCopy.title(res: Resources): String = when (kind) {
    DatabaseCopyKind.BEFORE_UPGRADE ->
        schemaVersion
            ?.let { res.getString(R.string.settings_copy_before_upgrade_version, it) }
            ?: res.getString(R.string.settings_copy_before_upgrade)

    DatabaseCopyKind.DAMAGED -> res.getString(R.string.settings_copy_damaged)

    DatabaseCopyKind.BEFORE_RESTORE -> res.getString(R.string.settings_copy_before_restore)
}

@Composable
private fun rememberTimeFormatter(): DateTimeFormatter {
    val locale = currentLocale()
    return remember(locale) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)
    }
}

@Composable
private fun rememberDayFormatter(): DateTimeFormatter {
    val locale = currentLocale()
    return remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
}

private fun formatTime(millis: Long, formatter: DateTimeFormatter): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(formatter)

/** The database file was replaced: start a fresh process so no screen or worker keeps the old one. */
private fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    context.startActivity(Intent.makeRestartActivityTask(launch.component))
    exitProcess(0)
}

private const val MIME = "application/vnd.sqlite3"
private const val ZIP_MIME = "application/zip"

/** Some providers label a zip differently, or not at all. */
private val IMPORT_MIMES = arrayOf(ZIP_MIME, "application/x-zip-compressed", "application/octet-stream")

@Preview
@Composable
private fun DataBackupPreview() {
    TaskmoniumTheme {
        DataBackupContent(
            uiState = DataBackupUiState(
                databaseSizeBytes = 2_400_000,
                copies = listOf(
                    DatabaseCopy(
                        "before-upgrade-v4-20261201-115853.db",
                        DatabaseCopyKind.BEFORE_UPGRADE,
                        0,
                        2_000_000,
                        4,
                    ),
                ),
            ),
            onBack = {},
            onBackUp = {},
            onRestoreFile = {},
            onSaveCopy = {},
            onEvent = {},
        )
    }
}
