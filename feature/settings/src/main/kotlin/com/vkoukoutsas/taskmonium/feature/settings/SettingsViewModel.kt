package com.vkoukoutsas.taskmonium.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.app.AppVersionProvider
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.UsageRetention
import com.vkoukoutsas.taskmonium.core.model.UserPreferences
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import dagger.hilt.android.lifecycle.HiltViewModel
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
        /** FIT-11: Health Connect connection, sync and import. */
        val fitness: FitnessSyncStatus? = null,
        /** HCD-12: stored rows per Health Connect type. */
        val healthCounts: Map<HealthDataType, Int> = emptyMap(),
    ) : SettingsUiState
}

sealed interface SettingsEvent {
    data class SetThemeMode(val mode: ThemeMode) : SettingsEvent
    data class SetDynamicColor(val enabled: Boolean) : SettingsEvent
    data class SetWeekStart(val weekStart: WeekStart) : SettingsEvent
    data class SetUsageRetention(val retention: UsageRetention) : SettingsEvent
    data object Resumed : SettingsEvent

    /** FIT-10 "Show fitness". */
    data class SetFitnessEnabled(val enabled: Boolean) : SettingsEvent

    /** FIT-14 "Goal reached" notifications. */
    data class SetCelebrateFitness(val enabled: Boolean) : SettingsEvent

    /** The Health Connect dialog closed. */
    data object HealthPermissionsChanged : SettingsEvent
    data object SyncFitness : SettingsEvent
    data object ReimportHistory : SettingsEvent

    /** Revoke Health Connect access; imported data is kept. */
    data object DisconnectHealthConnect : SettingsEvent

    /** PROD-12 B: delete everything imported from Health Connect (disconnects first when connected). */
    data object DeleteFitnessData : SettingsEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val userDataRepository: UserDataRepository,
    private val usageRepository: UsageRepository,
    appRepository: AppRepository,
    private val fitnessRepository: FitnessRepository,
    appVersionProvider: AppVersionProvider,
) : ViewModel() {

    private val appVersion: String = appVersionProvider.versionName()

    private val hasAccess = MutableStateFlow(usageRepository.hasUsageAccess())

    val uiState: StateFlow<SettingsUiState> = combine(
        userDataRepository.userPreferences,
        hasAccess,
        usageRepository.lastRefreshedAt,
        appRepository.observeApps(),
        combine(fitnessRepository.status, fitnessRepository.observeStoredCounts(), ::Pair),
    ) { prefs, access, last, apps, (fitness, counts) ->
        SettingsUiState.Success(
            prefs,
            access,
            last,
            appVersion,
            hiddenAppCount = apps.count { it.isExcluded },
            fitness = fitness,
            healthCounts = counts,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState.Loading)

    fun onEvent(event: SettingsEvent) {
        when (event) {
            is SettingsEvent.SetThemeMode -> viewModelScope.launch { userDataRepository.setThemeMode(event.mode) }

            is SettingsEvent.SetDynamicColor -> viewModelScope.launch {
                userDataRepository.setDynamicColor(event.enabled)
            }

            is SettingsEvent.SetWeekStart -> viewModelScope.launch { userDataRepository.setWeekStart(event.weekStart) }

            is SettingsEvent.SetUsageRetention -> viewModelScope.launch {
                userDataRepository.setUsageRetention(event.retention)
            }

            SettingsEvent.Resumed -> {
                hasAccess.value = usageRepository.hasUsageAccess()
                viewModelScope.launch { fitnessRepository.refreshConnection() }
            }

            is SettingsEvent.SetFitnessEnabled -> viewModelScope.launch {
                userDataRepository.setFitnessEnabled(event.enabled)
            }

            is SettingsEvent.SetCelebrateFitness -> viewModelScope.launch {
                userDataRepository.setCelebrateFitnessGoals(event.enabled)
            }

            SettingsEvent.HealthPermissionsChanged, SettingsEvent.SyncFitness -> viewModelScope.launch {
                fitnessRepository.refreshConnection()
                fitnessRepository.sync()
                fitnessRepository.importIfNeeded()
            }

            SettingsEvent.ReimportHistory -> viewModelScope.launch { fitnessRepository.reimportHistory() }

            SettingsEvent.DisconnectHealthConnect -> viewModelScope.launch { fitnessRepository.disconnect() }

            SettingsEvent.DeleteFitnessData -> viewModelScope.launch { fitnessRepository.deleteFitnessData() }
        }
    }

    /** The permissions the Connect / Allow buttons ask for. */
    suspend fun healthPermissionsToRequest(): Set<String> = fitnessRepository.permissionsToRequest()
}
