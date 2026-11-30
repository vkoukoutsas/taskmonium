package com.vkoukoutsas.taskmonium.feature.today

import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.PeriodUsage
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import java.time.LocalDate

sealed interface TodayUiState {
    data object Loading : TodayUiState

    /** Usage access is off (never granted, or revoked in Settings). */
    data object NoUsageAccess : TodayUiState

    data class Success(
        val period: UsagePeriod,
        val today: LocalDate,
        val canGoBack: Boolean,
        val canGoForward: Boolean,
        /** Apps (most used first), chart buckets and stats for [period]. */
        val usage: PeriodUsage,
        val isRefreshing: Boolean,
    ) : TodayUiState {
        val isCurrent: Boolean get() = period.isCurrent(today)
    }
}

sealed interface TodayEvent {
    /** Range selector (RANGE-04). Keeps the place: viewing September then picking Week shows September's first week. */
    data class SelectKind(val kind: PeriodKind) : TodayEvent

    /** ◀ / ▶ / "Now" (RANGE-05). */
    data object Previous : TodayEvent
    data object Next : TodayEvent
    data object GoToNow : TodayEvent

    /** Period picker (RANGE-07). Clamped to [first recorded day, today]. */
    data class SelectPeriod(val period: UsagePeriod) : TodayEvent

    data object Refresh : TodayEvent

    /** Screen became visible: re-check access and pull fresh events. */
    data object Resumed : TodayEvent
}
