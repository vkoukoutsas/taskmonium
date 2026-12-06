package com.vkoukoutsas.taskmonium.feature.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.repository.AutoBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DatabaseBackupRepository
import com.vkoukoutsas.taskmonium.core.model.AutoBackupOutcome
import com.vkoukoutsas.taskmonium.core.model.AutoBackupStatus
import com.vkoukoutsas.taskmonium.core.model.BackupCheck
import com.vkoukoutsas.taskmonium.core.model.BackupSummary
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopy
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
) {
    /** RES-08: Android's Google backup stops updating an app's backup above 25 MB. */
    val nearCloudLimit: Boolean get() = databaseSizeBytes >= CLOUD_WARNING_BYTES

    companion object {
        const val CLOUD_WARNING_BYTES = 20L * 1024 * 1024
    }
}

sealed interface DataBackupEvent {
    data class BackUp(val uri: Uri) : DataBackupEvent
    data class SaveCopy(val name: String, val uri: Uri) : DataBackupEvent
    data class Check(val uri: Uri) : DataBackupEvent
    data class CheckCopy(val name: String) : DataBackupEvent
    data object ConfirmRestore : DataBackupEvent
    data object DismissRestore : DataBackupEvent

    /** A folder from the system folder picker for the weekly copy; null turns it off. */
    data class SetAutoBackupFolder(val tree: Uri?) : DataBackupEvent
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
) : ViewModel() {

    private val busy = MutableStateFlow(false)
    private val pending = MutableStateFlow<BackupSummary?>(null)
    private val size = MutableStateFlow(backups.databaseSizeBytes())
    private val _effects = Channel<DataBackupEffect>(Channel.BUFFERED)
    val effects: Flow<DataBackupEffect> = _effects.receiveAsFlow()

    val uiState: StateFlow<DataBackupUiState> =
        combine(size, backups.copies, busy, pending, autoBackups.status) { s, c, b, p, auto ->
            DataBackupUiState(s, c, b, p, auto)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DataBackupUiState())

    fun onEvent(event: DataBackupEvent) {
        when (event) {
            is DataBackupEvent.BackUp -> run("The backup could not be written.") {
                val bytes = backups.backUpTo(event.uri)
                size.value = backups.databaseSizeBytes()
                say("Backup saved (${formatBytes(bytes)})")
            }

            is DataBackupEvent.SaveCopy -> run("The copy could not be saved.") {
                backups.saveCopyTo(event.name, event.uri)
                say("Copy saved")
            }

            is DataBackupEvent.Check -> run("The file could not be read.") { show(backups.check(event.uri)) }

            is DataBackupEvent.CheckCopy -> run("The copy could not be read.") { show(backups.checkCopy(event.name)) }

            DataBackupEvent.ConfirmRestore -> run("Nothing was changed.") {
                pending.value = null
                backups.restoreChecked()
                _effects.send(DataBackupEffect.Restart)
            }

            DataBackupEvent.DismissRestore -> pending.value = null

            is DataBackupEvent.SetAutoBackupFolder -> run("The folder could not be used.") {
                say(autoBackupMessage(autoBackups.setFolder(event.tree)))
            }
        }
    }

    private suspend fun show(check: BackupCheck) {
        when (check) {
            is BackupCheck.Valid -> pending.value = check.summary
            is BackupCheck.Invalid -> say(check.reason)
        }
    }

    private suspend fun say(text: String) = _effects.send(DataBackupEffect.Message(text))

    private fun run(failure: String, block: suspend () -> Unit) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            try {
                block()
            } catch (e: IOException) {
                say(e.message ?: failure)
            } finally {
                busy.value = false
            }
        }
    }

    companion object {
        /** File name the picker suggests: `taskmonium-backup-2026-12-01.db`. */
        fun suggestedName(today: LocalDate = LocalDate.now()): String = "taskmonium-backup-$today.db"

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
