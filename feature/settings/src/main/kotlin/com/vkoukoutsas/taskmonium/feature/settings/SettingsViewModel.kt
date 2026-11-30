package com.vkoukoutsas.taskmonium.feature.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.UserPreferences
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface SettingsUiState {
    data object Loading : SettingsUiState
    data class Success(
        val preferences: UserPreferences,
        val hasUsageAccess: Boolean,
        val lastRefreshedAt: Long?,
        val appVersion: String,
        /** Apps currently left out of totals (SET-04), by the user or by default. */
        val hiddenAppCount: Int = 0,
    ) : SettingsUiState
}

sealed interface SettingsEvent {
    data class SetThemeMode(val mode: ThemeMode) : SettingsEvent
    data class SetDynamicColor(val enabled: Boolean) : SettingsEvent
    data class SetWeekStart(val weekStart: WeekStart) : SettingsEvent
    data object Resumed : SettingsEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext context: Context, // only to read the installed version name once
    private val userDataRepository: UserDataRepository,
    private val usageRepository: UsageRepository,
    appRepository: AppRepository,
) : ViewModel() {

    private val appVersion: String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

    private val hasAccess = MutableStateFlow(usageRepository.hasUsageAccess())

    val uiState: StateFlow<SettingsUiState> = combine(
        userDataRepository.userPreferences,
        hasAccess,
        usageRepository.lastRefreshedAt,
        appRepository.observeApps(),
    ) { prefs, access, last, apps ->
        SettingsUiState.Success(prefs, access, last, appVersion, hiddenAppCount = apps.count { it.isExcluded })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState.Loading)

    fun onEvent(event: SettingsEvent) {
        when (event) {
            is SettingsEvent.SetThemeMode -> viewModelScope.launch { userDataRepository.setThemeMode(event.mode) }

            is SettingsEvent.SetDynamicColor -> viewModelScope.launch {
                userDataRepository.setDynamicColor(event.enabled)
            }

            is SettingsEvent.SetWeekStart -> viewModelScope.launch { userDataRepository.setWeekStart(event.weekStart) }

            SettingsEvent.Resumed -> hasAccess.value = usageRepository.hasUsageAccess()
        }
    }
}
