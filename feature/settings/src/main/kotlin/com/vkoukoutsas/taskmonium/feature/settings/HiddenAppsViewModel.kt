package com.vkoukoutsas.taskmonium.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * SET-04: every app that is hidden from totals, and every default the user overrode, with a way back.
 * Hide (DET-02) only filters reporting; detail is kept, so showing an app again restores its whole history.
 */
sealed interface HiddenAppsUiState {
    data object Loading : HiddenAppsUiState

    data class Success(
        /** Hidden by the user (whatever the default). */
        val hiddenByYou: List<TrackedApp>,
        /** Hidden by default and never touched: launchers, System UI, components without a launcher icon. */
        val hiddenByDefault: List<TrackedApp>,
        /** Hidden by default, but the user chose to show it. */
        val shownByYou: List<TrackedApp>,
    ) : HiddenAppsUiState {
        val isEmpty: Boolean get() = hiddenByYou.isEmpty() && hiddenByDefault.isEmpty() && shownByYou.isEmpty()
    }
}

sealed interface HiddenAppsEvent {
    /** Count the app in totals again. */
    data class Show(val app: TrackedApp) : HiddenAppsEvent

    /** Drop the user's choice: the app follows its default again. */
    data class ResetToDefault(val app: TrackedApp) : HiddenAppsEvent

    /** Restore the choice an earlier change replaced (snackbar Undo). */
    data class Undo(val packageName: String, val previousChoice: Boolean?) : HiddenAppsEvent
}

/** One-off message for the snackbar, with the event that undoes the change; the screen words it (I18N-01). */
data class HiddenAppsMessage(val change: Change, val appLabel: String, val undo: HiddenAppsEvent.Undo) {
    enum class Change { COUNTS_AGAIN, HIDDEN_AGAIN, RESET }
}

@HiltViewModel
class HiddenAppsViewModel @Inject constructor(private val appRepository: AppRepository) : ViewModel() {

    val uiState: StateFlow<HiddenAppsUiState> = appRepository.observeApps().map { apps ->
        HiddenAppsUiState.Success(
            hiddenByYou = apps.filter { it.isExcluded && it.hasUserChoice },
            hiddenByDefault = apps.filter { it.isExcluded && !it.hasUserChoice },
            shownByYou = apps.filter { !it.isExcluded && it.hasUserChoice && it.isExcludedByDefault },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HiddenAppsUiState.Loading)

    private val _messages = Channel<HiddenAppsMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun onEvent(event: HiddenAppsEvent) {
        when (event) {
            // Not hidden by default: dropping the choice shows it and keeps the data clean. Otherwise override it.
            is HiddenAppsEvent.Show -> change(
                event.app,
                newChoice = if (event.app.isExcludedByDefault) false else null,
                change = HiddenAppsMessage.Change.COUNTS_AGAIN,
            )

            is HiddenAppsEvent.ResetToDefault -> change(
                event.app,
                newChoice = null,
                change = if (event.app.isExcludedByDefault) {
                    HiddenAppsMessage.Change.HIDDEN_AGAIN
                } else {
                    HiddenAppsMessage.Change.RESET
                },
            )

            is HiddenAppsEvent.Undo -> viewModelScope.launch {
                appRepository.setExcluded(event.packageName, event.previousChoice)
            }
        }
    }

    private fun change(app: TrackedApp, newChoice: Boolean?, change: HiddenAppsMessage.Change) {
        val previousChoice = if (app.hasUserChoice) app.isExcluded else null
        viewModelScope.launch {
            appRepository.setExcluded(app.packageName, newChoice)
            _messages.send(HiddenAppsMessage(change, app.label, HiddenAppsEvent.Undo(app.packageName, previousChoice)))
        }
    }
}
