package com.vkoukoutsas.taskmonium.feature.today

import com.vkoukoutsas.taskmonium.core.model.DailyUsage
import com.vkoukoutsas.taskmonium.core.model.DayTotal
import java.time.LocalDate

sealed interface TodayUiState {
    data object Loading : TodayUiState

    /** Usage access is off (never granted, or revoked in Settings). */
    data object NoUsageAccess : TodayUiState

    data class Success(
        val date: LocalDate,
        val isToday: Boolean,
        val canGoBack: Boolean,
        val canGoForward: Boolean,
        val usage: DailyUsage,
        /** 7 days ending at [date], for the mini chart. */
        val week: List<DayTotal>,
        val isRefreshing: Boolean,
    ) : TodayUiState
}

sealed interface TodayEvent {
    data object PreviousDay : TodayEvent
    data object NextDay : TodayEvent
    data object GoToToday : TodayEvent
    data class SelectDay(val date: LocalDate) : TodayEvent
    data object Refresh : TodayEvent

    /** Screen became visible: re-check access and pull fresh events. */
    data object Resumed : TodayEvent
}
