package com.vkoukoutsas.taskmonium.feature.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.export.ExportRepository
import com.vkoukoutsas.taskmonium.core.data.export.ImportRepository
import com.vkoukoutsas.taskmonium.core.data.repository.AutoBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DatabaseBackupRepository
import com.vkoukoutsas.taskmonium.core.model.AutoBackupOutcome
import com.vkoukoutsas.taskmonium.core.model.AutoBackupStatus
import com.vkoukoutsas.taskmonium.core.model.BackupCheck
import com.vkoukoutsas.taskmonium.core.model.BackupSummary
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopy
import com.vkoukoutsas.taskmonium.core.model.ExportSummary
import com.vkoukoutsas.taskmonium.core.model.ImportCounts
import com.vkoukoutsas.taskmonium.core.model.ImportException
import com.vkoukoutsas.taskmonium.core.model.ImportPreview
import com.vkoukoutsas.taskmonium.core.model.ImportSource
import com.vkoukoutsas.taskmonium.core.model.formatBytes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDate
import javax.inject.Inject

data class DataBackupUiState(
    val databaseSizeBytes: Long = 0,
    val copies: List<DatabaseCopy> = emptyList(),
    /** A backup or restore is running: buttons are disabled. */
    val busy: Boolean = false,
    /** A checked backup waiting for the user's confirmation. */
    val pendingRestore: BackupSummary? = null,
    /** The weekly copy to a folder (D-2). */
    val autoBackup: AutoBackupStatus = AutoBackupStatus(),
    /** DATA-14: how far an export in the open format is (0..1); null when none is running. */
    val exportProgress: Float? = null,
    /** DATA-08: a checked export waiting for the user's confirmation (and answer: whose phone). */
    val pendingImport: ImportPreview? = null,
) {
    /** RES-08: Android's Google backup stops updating an app's backup above 25 MB. */
    val nearCloudLimit: Boolean get() = databaseSizeBytes >= CLOUD_WARNING_BYTES

    /** The bar at the top for work without its own progress (an export shows its progress in its row). */
    val showsBusyBar: Boolean get() = busy && exportProgress == null

    companion object {
        const val CLOUD_WARNING_BYTES = 20L * 1024 * 1024
    }
}

sealed interface DataBackupEvent {
    data class BackUp(val uri: Uri) : DataBackupEvent

    /** DATA-01: the file chosen in the "Save as" picker for an export in the open format. */
    data class Export(val uri: Uri) : DataBackupEvent
    data class SaveCopy(val name: String, val uri: Uri) : DataBackupEvent
    data class Check(val uri: Uri) : DataBackupEvent
    data class CheckCopy(val name: String) : DataBackupEvent
    data object ConfirmRestore : DataBackupEvent
    data object DismissRestore : DataBackupEvent

    /** A folder from the system folder picker for the weekly copy; null turns it off. */
    data class SetAutoBackupFolder(val tree: Uri?) : DataBackupEvent
}

/** DATA-08 / DATA-14: "Import backup" of an export in the open format. */
sealed interface ImportEvent : DataBackupEvent {
    /** The file chosen in the "Open" picker: read and checked, then previewed. */
    data class Preview(val uri: Uri) : ImportEvent

    /** Import the previewed file; [source] answers "whose phone" when the preview did not know. */
    data class Confirm(val source: ImportSource) : ImportEvent
    data object Dismiss : ImportEvent
}

/** One-off effects: a snackbar text, or the restart after a restore. */
sealed interface DataBackupEffect {
    data class Message(val text: String) : DataBackupEffect
    data object Restart : DataBackupEffect
}

/** D-2: Settings → Data & backup. */
@HiltViewModel
class DataBackupViewModel @Inject constructor(
    private val backups: DatabaseBackupRepository,
    private val autoBackups: AutoBackupRepository,
    private val exports: ExportRepository,
    private val imports: ImportRepository,
) : ViewModel() {

    private val busy = MutableStateFlow(false)
    private val pending = MutableStateFlow<BackupSummary?>(null)
    private val size = MutableStateFlow(backups.databaseSizeBytes())
    private val exportProgress = MutableStateFlow<Float?>(null)
    private val pendingImport = MutableStateFlow<ImportPreview?>(null)
    private val _effects = Channel<DataBackupEffect>(Channel.BUFFERED)
    val effects: Flow<DataBackupEffect> = _effects.receiveAsFlow()

    val uiState: StateFlow<DataBackupUiState> =
        combine(size, backups.copies, busy, pending, autoBackups.status) { s, c, b, p, auto ->
            DataBackupUiState(s, c, b, p, auto)
        }.combine(exportProgress) { state, progress -> state.copy(exportProgress = progress) }
            .combine(pendingImport) { state, preview -> state.copy(pendingImport = preview) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DataBackupUiState())

    /** The name the "Save as" picker offers for an export. */
    fun suggestedExportName(): String = exports.suggestedFileName()

    fun onEvent(event: DataBackupEvent) {
        when (event) {
            is DataBackupEvent.BackUp -> launchTask("The backup could not be written.") {
                val bytes = backups.backUpTo(event.uri)
                size.value = backups.databaseSizeBytes()
                say("Backup saved (${formatBytes(bytes)})")
            }

            is DataBackupEvent.Export -> launchTask("The export could not be written.") { export(event.uri) }

            is DataBackupEvent.SaveCopy -> launchTask("The copy could not be saved.") {
                backups.saveCopyTo(event.name, event.uri)
                say("Copy saved")
            }

            is DataBackupEvent.Check -> launchTask("The file could not be read.") { show(backups.check(event.uri)) }

            is DataBackupEvent.CheckCopy -> launchTask("The copy could not be read.") {
                show(backups.checkCopy(event.name))
            }

            DataBackupEvent.ConfirmRestore -> launchTask("Nothing was changed.") {
                pending.value = null
                backups.restoreChecked()
                _effects.send(DataBackupEffect.Restart)
            }

            DataBackupEvent.DismissRestore -> pending.value = null

            is DataBackupEvent.SetAutoBackupFolder -> launchTask("The folder could not be used.") {
                say(autoBackupMessage(autoBackups.setFolder(event.tree)))
            }

            is ImportEvent -> onImport(event)
        }
    }

    private fun onImport(event: ImportEvent) {
        when (event) {
            is ImportEvent.Preview -> launchTask("The file could not be read.") {
                pendingImport.value = imports.preview(event.uri)
            }

            is ImportEvent.Confirm -> launchTask("Nothing was changed.") {
                pendingImport.value = null
                say(importMessage(imports.importPreviewed(event.source)))
            }

            ImportEvent.Dismiss -> {
                pendingImport.value = null
                imports.discard()
            }
        }
    }

    private suspend fun export(uri: Uri) {
        exportProgress.value = 0f
        try {
            say(exportMessage(exports.exportTo(uri) { exportProgress.value = it }))
        } finally {
            exportProgress.value = null
        }
    }

    private suspend fun show(check: BackupCheck) {
        when (check) {
            is BackupCheck.Valid -> pending.value = check.summary
            is BackupCheck.Invalid -> say(check.reason)
        }
    }

    private suspend fun say(text: String) = _effects.send(DataBackupEffect.Message(text))

    private fun launchTask(failure: String, block: suspend () -> Unit) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            try {
                block()
            } catch (e: IOException) {
                say(e.message ?: failure)
            } catch (e: ImportException) {
                say(e.message ?: failure)
            } finally {
                busy.value = false
            }
        }
    }

    companion object {
        /** File name the picker suggests: `taskmonium-backup-2026-12-01.db`. */
        fun suggestedName(today: LocalDate = LocalDate.now()): String = "taskmonium-backup-$today.db"

        /** The snackbar after an export: size and how many sessions over which days. */
        internal fun exportMessage(summary: ExportSummary): String {
            val sessions = if (summary.sessionCount == 1) "1 session" else "${summary.sessionCount} sessions"
            val first = summary.firstDay
            val last = summary.lastDay
            val days = when {
                first == null || last == null -> ""
                first == last -> " of $first"
                else -> " from $first to $last"
            }
            return "Export saved (${formatBytes(summary.bytes)}, $sessions$days)"
        }

        /** The snackbar after an import: what was added; what this phone already had is not news. */
        internal fun importMessage(counts: ImportCounts): String {
            if (counts.addsNothing) return "Nothing new: everything in this file is already here"
            val parts = listOfNotNull(
                counts.sessionsAdded.takeIf { it > 0 }?.let { plural(it, "session") },
                counts.categoriesAdded.takeIf { it > 0 }?.let { plural(it, "category", "categories") },
                counts.goalsAdded.takeIf { it > 0 }?.let { plural(it, "goal") },
                counts.entriesAdded.takeIf { it > 0 }?.let { plural(it, "log entry", "log entries") },
                counts.appsAdded.takeIf { it > 0 }?.let { plural(it, "app") },
            )
            val replaced = counts.sessionsRemoved.takeIf { it > 0 }?.let { ", ${plural(it, "older session")} replaced" }
            return "Imported " + parts.joinToString(", ").ifEmpty { "changes" } + replaced.orEmpty()
        }

        internal fun plural(count: Int, one: String, many: String = one + "s"): String =
            if (count == 1) "1 $one" else "$count $many"

        /** The snackbar after choosing a folder or turning automatic backup off. */
        internal fun autoBackupMessage(outcome: AutoBackupOutcome): String = when (outcome) {
            AutoBackupOutcome.Off -> "Automatic backup is off. Copies already in the folder stay there."

            AutoBackupOutcome.NotDue -> "Automatic backup is on"

            is AutoBackupOutcome.Saved ->
                "Weekly backup is on. First copy saved (${formatBytes(outcome.sizeBytes)})"

            is AutoBackupOutcome.Failed -> "The folder is set, but the first copy failed: ${outcome.reason}"
        }
    }
}
