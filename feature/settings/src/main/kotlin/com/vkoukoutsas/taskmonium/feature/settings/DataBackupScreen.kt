package com.vkoukoutsas.taskmonium.feature.settings

import android.content.Context
import android.content.Intent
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.AutoBackupPolicy
import com.vkoukoutsas.taskmonium.core.model.AutoBackupStatus
import com.vkoukoutsas.taskmonium.core.model.BackupSummary
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopy
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopyKind
import com.vkoukoutsas.taskmonium.core.model.formatBytes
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
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is DataBackupEffect.Message -> snackbar.showSnackbar(effect.text, withDismissAction = true)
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
        goalHistory = { GoalHistoryRow(enabled = !uiState.busy) },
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
    /** GOAL-19: the "Recalculate goal history" row (its own view model). */
    goalHistory: @Composable () -> Unit = {},
    onChooseAutoFolder: () -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Data & backup") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            item { SectionHeader("Backup") }
            item {
                ListItem(
                    content = { Text("Back up now") },
                    supportingContent = {
                        Text(
                            "An exact copy of your history, goals, goal log, categories and hidden apps, saved " +
                                "where you choose: Downloads, a cloud drive or a USB stick. App settings such as " +
                                "the theme are not included.",
                        )
                    },
                    leadingContent = { Icon(Icons.Outlined.Backup, contentDescription = null) },
                    modifier = Modifier.clickable(enabled = !uiState.busy, onClick = onBackUp),
                )
            }
            item { ExportRow(progress = uiState.exportProgress, enabled = !uiState.busy, onExport = onExport) }
            item { ImportRow(enabled = !uiState.busy, onImport = onImport) }
            item { goalHistory() }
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
                    content = { Text("Restore from a backup") },
                    supportingContent = {
                        Text(
                            "Replaces everything on this phone with a backup file. Your current data is kept as " +
                                "a copy first, and Taskmonium restarts.",
                        )
                    },
                    leadingContent = { Icon(Icons.Outlined.Restore, contentDescription = null) },
                    modifier = Modifier.clickable(enabled = !uiState.busy, onClick = onRestoreFile),
                )
            }
            item {
                ListItem(
                    content = { Text("Database size") },
                    supportingContent = {
                        Text(
                            formatBytes(uiState.databaseSizeBytes) + if (uiState.nearCloudLimit) {
                                ". Android's Google backup stops updating above 25 MB: back up here regularly."
                            } else {
                                ""
                            },
                        )
                    },
                )
            }
            item { HorizontalDivider() }
            item { SectionHeader("Kept on this phone") }
            item {
                Text(
                    "Taskmonium keeps a copy before each database upgrade and before a restore, and moves a " +
                        "damaged database aside instead of deleting it. These copies are not part of Android's " +
                        "backup.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (uiState.copies.isEmpty()) {
                item { ListItem(content = { Text("No copies yet") }) }
            }
            items(uiState.copies, key = { it.name }) { copy ->
                CopyRow(
                    copy = copy,
                    enabled = !uiState.busy,
                    onSave = { onSaveCopy(copy) },
                    onRestore = { onEvent(DataBackupEvent.CheckCopy(copy.name)) },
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
    }
}

@Composable
private fun DamagedNotice(copy: DatabaseCopy) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        ListItem(
            content = { Text("Your database was damaged") },
            supportingContent = {
                Text(
                    "On ${formatTime(copy.createdAtMillis)} Taskmonium found its database damaged, started a new " +
                        "one and kept the damaged file below. Restore your latest backup to get your history back.",
                )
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
    ListItem(
        content = { Text("Back up every week") },
        supportingContent = { Text(autoBackupText(status) { formatTime(it) }) },
        leadingContent = { Icon(Icons.Outlined.EventRepeat, contentDescription = null) },
        trailingContent = {
            if (status.enabled) TextButton(onClick = onTurnOff, enabled = enabled) { Text("Turn off") }
        },
        modifier = Modifier.clickable(enabled = enabled, onClick = onChoose),
    )
}

/** What the weekly-backup row says; [time] formats a moment. */
internal fun autoBackupText(status: AutoBackupStatus, time: (Long) -> String): String {
    val folder = status.folderName ?: return "Off. Choose a folder, for example one your cloud drive syncs: a " +
        "backup and an export are saved there every week and the last ${AutoBackupPolicy.KEEP} of each are kept."
    val last = status.lastBackupAt?.let { "last ${time(it)}" } ?: "no copy yet"
    val failed = if (status.lastFailed) ". The last try failed; tap to choose the folder again." else ""
    return "To \"$folder\" · $last · keeps ${AutoBackupPolicy.KEEP}$failed"
}

@Composable
private fun CopyRow(copy: DatabaseCopy, enabled: Boolean, onSave: () -> Unit, onRestore: () -> Unit) {
    ListItem(
        content = { Text(copy.title()) },
        supportingContent = { Text("${formatTime(copy.createdAtMillis)} · ${formatBytes(copy.sizeBytes)}") },
        trailingContent = {
            Row {
                TextButton(onClick = onSave, enabled = enabled) { Text("Save") }
                if (copy.kind != DatabaseCopyKind.DAMAGED) {
                    TextButton(onClick = onRestore, enabled = enabled) { Text("Restore") }
                }
            }
        },
    )
}

@Composable
private fun RestoreDialog(summary: BackupSummary, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val first = summary.firstDay
    val days = when {
        first == null -> "no usage history"
        first == summary.lastDay -> "usage from ${first.format(DAY)}"
        else -> "usage from ${first.format(DAY)} to ${summary.lastDay?.format(DAY)}"
    }
    val goals = if (summary.goalCount == 1L) "1 goal" else "${summary.goalCount} goals"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restore this backup?") },
        text = {
            Text(
                "It holds $days and $goals (${formatBytes(summary.sizeBytes)}). Everything on this phone is " +
                    "replaced; your current data is kept as a copy first. Taskmonium restarts, then copies the " +
                    "usage Android still keeps (about a week) on top.",
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Restore") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun DatabaseCopy.title(): String = when (kind) {
    DatabaseCopyKind.BEFORE_UPGRADE -> "Before an upgrade" + (schemaVersion?.let { " (database version $it)" } ?: "")
    DatabaseCopyKind.DAMAGED -> "Damaged database"
    DatabaseCopyKind.BEFORE_RESTORE -> "Before a restore"
}

private fun formatTime(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(TIME)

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
private val TIME: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
private val DAY: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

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
