package com.vkoukoutsas.taskmonium

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.message.AppMessage
import com.vkoukoutsas.taskmonium.core.common.message.AppMessageAction
import com.vkoukoutsas.taskmonium.core.common.message.AppMessages
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.UserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

sealed interface MainActivityUiState {
    /** DataStore not read yet: keep the splash screen up. */
    data object Loading : MainActivityUiState

    data class Ready(
        val preferences: UserPreferences,
        /** Decided once per launch: onboarding until it was completed AND usage access is on. */
        val showOnboarding: Boolean,
    ) : MainActivityUiState
}

@HiltViewModel
class MainActivityViewModel @Inject constructor(
    userDataRepository: UserDataRepository,
    private val usageRepository: UsageRepository,
    private val appMessages: AppMessages,
) : ViewModel() {
    /** UI-03: shown in the app-wide snackbar. */
    val messages: Flow<AppMessage> = appMessages.messages

    private var hadUsageAccess: Boolean? = null

    val uiState: StateFlow<MainActivityUiState> = userDataRepository.userPreferences
        .map { prefs ->
            MainActivityUiState.Ready(
                preferences = prefs,
                showOnboarding = !prefs.hasCompletedOnboarding || !usageRepository.hasUsageAccess(),
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MainActivityUiState.Loading)

    /** UI-03: on every resume; tells once when usage access was on and is now off (turned off in system Settings). */
    fun onResume() {
        val hasAccess = usageRepository.hasUsageAccess()
        if (hadUsageAccess == true && !hasAccess) {
            appMessages.post(
                AppMessage(
                    "Usage access was turned off, so screen time isn't updated.",
                    actionLabel = "Turn on",
                    action = AppMessageAction.OPEN_USAGE_ACCESS,
                ),
            )
        }
        hadUsageAccess = hasAccess
    }
}
