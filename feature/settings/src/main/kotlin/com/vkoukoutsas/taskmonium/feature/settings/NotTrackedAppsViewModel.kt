package com.vkoukoutsas.taskmonium.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.repository.TrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.model.TrackingPolicy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** DNT-06: apps whose detail is not tracked (Keep daily totals or Erase and exclude), by name. */
sealed interface NotTrackedAppsUiState {
    data object Loading : NotTrackedAppsUiState

    data class Success(val apps: List<TrackingPolicy>) : NotTrackedAppsUiState
}

sealed interface NotTrackedAppsEvent {
    /** DNT-07: store detail again from now on. */
    data class TrackAgain(val app: TrackingPolicy) : NotTrackedAppsEvent

    /** Confirmed in a dialog: the daily totals kept for the app are deleted too. */
    data class EraseAndExclude(val app: TrackingPolicy) : NotTrackedAppsEvent
}

/** I18N-01: what the snackbar reports; the screen words it. */
data class NotTrackedMessage(val kind: Kind, val appName: String) {
    enum class Kind { FAILED, TRACKED_AGAIN, ERASED }
}

@HiltViewModel
class NotTrackedAppsViewModel @Inject constructor(private val policies: TrackingPolicyRepository) : ViewModel() {
    val uiState: StateFlow<NotTrackedAppsUiState> = policies.observePolicies().map { list ->
        NotTrackedAppsUiState.Success(list.filter { it.isNotTracked }.sortedBy { it.displayName.lowercase() })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotTrackedAppsUiState.Loading)

    private val _messages = Channel<NotTrackedMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun onEvent(event: NotTrackedAppsEvent) {
        viewModelScope.launch {
            val result = runCatching {
                when (event) {
                    is NotTrackedAppsEvent.TrackAgain -> policies.trackAgain(event.app.packageName)
                    is NotTrackedAppsEvent.EraseAndExclude -> policies.eraseAndExclude(event.app.packageName)
                }
            }
            val name = when (event) {
                is NotTrackedAppsEvent.TrackAgain -> event.app.displayName
                is NotTrackedAppsEvent.EraseAndExclude -> event.app.displayName
            }
            val kind = when {
                result.isFailure -> NotTrackedMessage.Kind.FAILED
                event is NotTrackedAppsEvent.TrackAgain -> NotTrackedMessage.Kind.TRACKED_AGAIN
                else -> NotTrackedMessage.Kind.ERASED
            }
            _messages.send(NotTrackedMessage(kind, name))
        }
    }
}
