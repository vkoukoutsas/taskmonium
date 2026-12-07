package com.vkoukoutsas.taskmonium.feature.settings

import android.database.SQLException
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.export.ExportRepository
import com.vkoukoutsas.taskmonium.core.data.export.ImportRepository
import com.vkoukoutsas.taskmonium.core.data.repository.AutoBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DatabaseBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DeleteAllDataRepository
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
    /** SEC-03 / D-3: confirmation dialog for deleting all local data. */
    val confirmingDeleteAll: Boolean = false,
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

    /** SEC-03 / D-3: request, confirm, or dismiss wiping all local data. */
    data object RequestDeleteAllData : DataBackupEvent
    data object ConfirmDeleteAllData : DataBackupEvent
    data object DismissDeleteAllData : DataBackupEvent
}

/** DATA-08 / DATA-14: "Import backup" of an export in the open format. */
sealed interface ImportEvent : DataBackupEvent {
    /** The file chosen in the "Open" picker: read and checked, then previewed. */
    data class Preview(val uri: Uri) : ImportEvent

    /** Import the previewed file; [source] answers "whose phone" when the preview did not know. */
    data class Confirm(val source: ImportSource) : ImportEvent
    data object Dismiss : ImportEvent
}

/** I18N-01: what a snackbar reports; the screen words it ([backupMessageText]). */
sealed interface BackupMessage {
    /** A lower layer's reason ([detail], not translated yet) or, without one, a [fallback] text. */
    data class Failed(val detail: String?, @StringRes val fallback: Int) : BackupMessage
    data class BackupSaved(val bytes: Long) : BackupMessage
    data object CopySaved : BackupMessage
    data class Exported(val summary: ExportSummary) : BackupMessage
    data class Imported(val counts: ImportCounts) : BackupMessage
    data class AutoBackup(val outcome: AutoBackupOutcome) : BackupMessage
}

/** One-off effects: a snackbar message, or the restart after a restore. */
sealed interface DataBackupEffect {
    data class Message(val message: BackupMessage) : DataBackupEffect
    data object Restart : DataBackupEffect
}

/** D-2: Settings → Data & backup. */
@HiltViewModel
class DataBackupViewModel @Inject constructor(
    private val backups: DatabaseBackupRepository,
    private val autoBackups: AutoBackupRepository,
    private val exports: ExportRepository,
    private val imports: ImportRepository,
    private val deleteAllData: DeleteAllDataRepository,
) : ViewModel() {

    private val busy = MutableStateFlow(false)
    private val pending = MutableStateFlow<BackupSummary?>(null)
    private val size = MutableStateFlow(backups.databaseSizeBytes())
    private val exportProgress = MutableStateFlow<Float?>(null)
    private val pendingImport = MutableStateFlow<ImportPreview?>(null)
    private val confirmingDeleteAll = MutableStateFlow(false)
    private val _effects = Channel<DataBackupEffect>(Channel.BUFFERED)
    val effects: Flow<DataBackupEffect> = _effects.receiveAsFlow()

    val uiState: StateFlow<DataBackupUiState> =
        combine(size, backups.copies, busy, pending, autoBackups.status) { s, c, b, p, auto ->
            DataBackupUiState(s, c, b, p, auto)
        }.combine(exportProgress) { state, progress -> state.copy(exportProgress = progress) }
            .combine(pendingImport) { state, preview -> state.copy(pendingImport = preview) }
            .combine(confirmingDeleteAll) { state, confirming -> state.copy(confirmingDeleteAll = confirming) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DataBackupUiState())

    /** The name the "Save as" picker offers for an export. */
    fun suggestedExportName(): String = exports.suggestedFileName()

    fun onEvent(event: DataBackupEvent) {
        when (event) {
            is DataBackupEvent.BackUp -> launchTask(R.string.settings_msg_backup_failed) {
                val bytes = backups.backUpTo(event.uri)
                size.value = backups.databaseSizeBytes()
                say(BackupMessage.BackupSaved(bytes))
            }

            is DataBackupEvent.Export -> launchTask(R.string.settings_msg_export_failed) { export(event.uri) }

            is DataBackupEvent.SaveCopy -> launchTask(R.string.settings_msg_copy_failed) {
                backups.saveCopyTo(event.name, event.uri)
                say(BackupMessage.CopySaved)
            }

            is DataBackupEvent.Check -> launchTask(R.string.settings_msg_file_unreadable) {
                show(backups.check(event.uri))
            }

            is DataBackupEvent.CheckCopy -> launchTask(R.string.settings_msg_copy_unreadable) {
                show(backups.checkCopy(event.name))
            }

            DataBackupEvent.ConfirmRestore -> launchTask(R.string.settings_msg_nothing_changed) {
                pending.value = null
                backups.restoreChecked()
                _effects.send(DataBackupEffect.Restart)
            }

            DataBackupEvent.DismissRestore -> {
                pending.value = null
                viewModelScope.launch { backups.discardStaged() }
            }

            is DataBackupEvent.SetAutoBackupFolder -> launchTask(R.string.settings_msg_folder_failed) {
                say(BackupMessage.AutoBackup(autoBackups.setFolder(event.tree)))
            }

            DataBackupEvent.RequestDeleteAllData -> if (!busy.value) confirmingDeleteAll.value = true

            DataBackupEvent.DismissDeleteAllData -> confirmingDeleteAll.value = false

            DataBackupEvent.ConfirmDeleteAllData -> launchTask(R.string.settings_msg_delete_all_failed) {
                confirmingDeleteAll.value = false
                deleteAllData.deleteAllData()
                _effects.send(DataBackupEffect.Restart)
            }

            is ImportEvent -> onImport(event)
        }
    }

    private fun onImport(event: ImportEvent) {
        when (event) {
            is ImportEvent.Preview -> launchTask(R.string.settings_msg_file_unreadable) {
                pendingImport.value = imports.preview(event.uri)
            }

            is ImportEvent.Confirm -> launchTask(R.string.settings_msg_nothing_changed) {
                pendingImport.value = null
                say(BackupMessage.Imported(imports.importPreviewed(event.source)))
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
            say(BackupMessage.Exported(exports.exportTo(uri) { exportProgress.value = it }))
        } finally {
            exportProgress.value = null
        }
    }

    private suspend fun show(check: BackupCheck) {
        when (check) {
            is BackupCheck.Valid -> pending.value = check.summary
            is BackupCheck.Invalid -> say(BackupMessage.Failed(check.reason, R.string.settings_msg_file_unreadable))
        }
    }

    private suspend fun say(message: BackupMessage) = _effects.send(DataBackupEffect.Message(message))

    private fun launchTask(@StringRes failure: Int, block: suspend () -> Unit) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            try {
                block()
            } catch (e: IOException) {
                say(BackupMessage.Failed(e.message, failure))
            } catch (e: ImportException) {
                say(BackupMessage.Failed(e.message, failure))
            } catch (e: SQLException) {
                say(BackupMessage.Failed(e.message, failure))
            } finally {
                busy.value = false
            }
        }
    }

    companion object {
        /** File name the picker suggests: `taskmonium-backup-2026-12-01.db`. */
        fun suggestedName(today: LocalDate = LocalDate.now()): String = "taskmonium-backup-$today.db"
    }
}
