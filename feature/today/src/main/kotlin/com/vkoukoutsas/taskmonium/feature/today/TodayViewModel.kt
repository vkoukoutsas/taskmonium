package com.vkoukoutsas.taskmonium.feature.today

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TodayViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val usageRepository: UsageRepository,
    private val timeSource: TimeSource,
) : ViewModel() {

    /** Selected day survives rotation and process death (epoch day in SavedStateHandle). */
    private val selectedDate: StateFlow<LocalDate> =
        savedStateHandle.getStateFlow(KEY_DAY, timeSource.today().toEpochDay())
            .map(LocalDate::ofEpochDay)
            .stateIn(viewModelScope, SharingStarted.Eagerly, timeSource.today())

    private val hasAccess = MutableStateFlow(usageRepository.hasUsageAccess())
    private val isRefreshing = MutableStateFlow(false)

    val uiState: StateFlow<TodayUiState> = hasAccess.flatMapLatest { access ->
        if (!access) {
            flowOf(TodayUiState.NoUsageAccess)
        } else {
            selectedDate.flatMapLatest { date ->
                combine(
                    usageRepository.observeDailyUsage(date),
                    usageRepository.observeDayTotals(date.minusDays(6), date),
                    usageRepository.observeFirstDay(),
                    isRefreshing,
                ) { usage, week, firstDay, refreshing ->
                    val today = timeSource.today()
                    TodayUiState.Success(
                        date = date,
                        isToday = date == today,
                        canGoBack = firstDay != null && date > firstDay,
                        canGoForward = date < today,
                        usage = usage,
                        week = week,
                        isRefreshing = refreshing,
                    )
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState.Loading)

    fun onEvent(event: TodayEvent) {
        when (event) {
            TodayEvent.PreviousDay -> setDay(selectedDate.value.minusDays(1))
            TodayEvent.NextDay -> setDay(minOf(selectedDate.value.plusDays(1), timeSource.today()))
            TodayEvent.GoToToday -> setDay(timeSource.today())
            is TodayEvent.SelectDay -> setDay(minOf(event.date, timeSource.today()))
            TodayEvent.Refresh, TodayEvent.Resumed -> refresh()
        }
    }

    private fun setDay(date: LocalDate) {
        savedStateHandle[KEY_DAY] = date.toEpochDay()
    }

    private fun refresh() {
        hasAccess.value = usageRepository.hasUsageAccess()
        if (!hasAccess.value || isRefreshing.value) return
        viewModelScope.launch {
            isRefreshing.update { true }
            try {
                usageRepository.refresh()
            } finally {
                isRefreshing.update { false }
            }
        }
    }

    private companion object {
        const val KEY_DAY = "selected_epoch_day"
    }
}
