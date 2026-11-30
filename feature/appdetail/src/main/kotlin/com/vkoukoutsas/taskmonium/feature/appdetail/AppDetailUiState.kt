package com.vkoukoutsas.taskmonium.feature.appdetail

import com.vkoukoutsas.taskmonium.core.model.DayTotal
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import java.time.LocalDate

sealed interface AppDetailUiState {
    data object Loading : AppDetailUiState

    data class Success(
        val app: TrackedApp,
        val date: LocalDate,
        /** 7 days ending at [date], zero-filled. */
        val week: List<DayTotal>,
        val sessions: List<UsageSession>,
    ) : AppDetailUiState {
        val dayTotalMillis: Long get() = sessions.sumOf { it.durationMillis }
        val weekAverageMillis: Long get() = if (week.isEmpty()) 0 else week.sumOf { it.foregroundMillis } / week.size
        val longestSessionMillis: Long get() = sessions.maxOfOrNull { it.durationMillis } ?: 0
    }
}

sealed interface AppDetailEvent {
    data class SetHidden(val hidden: Boolean) : AppDetailEvent
}
