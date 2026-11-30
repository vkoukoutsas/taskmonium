package com.vkoukoutsas.taskmonium.feature.appdetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class AppDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    usageRepository: UsageRepository,
    private val appRepository: AppRepository,
) : ViewModel() {

    // Type-safe navigation stores AppDetailRoute's properties in SavedStateHandle under their names.
    // Reading them directly (instead of toRoute()) keeps this ViewModel unit-testable without Robolectric.
    private val packageName: String = checkNotNull(savedStateHandle["packageName"])
    private val date: LocalDate = LocalDate.ofEpochDay(checkNotNull(savedStateHandle.get<Long>("epochDay")))

    val uiState: StateFlow<AppDetailUiState> = combine(
        appRepository.observeApp(packageName),
        usageRepository.observeAppDayTotals(packageName, date.minusDays(6), date),
        usageRepository.observeSessions(packageName, date),
    ) { app, week, sessions ->
        AppDetailUiState.Success(
            app = app ?: TrackedApp(packageName = packageName, label = packageName),
            date = date,
            week = week,
            sessions = sessions,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppDetailUiState.Loading)

    fun onEvent(event: AppDetailEvent) {
        when (event) {
            is AppDetailEvent.SetHidden -> viewModelScope.launch {
                appRepository.setExcluded(packageName, event.hidden)
            }
        }
    }
}
