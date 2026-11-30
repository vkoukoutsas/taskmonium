package com.vkoukoutsas.taskmonium.feature.appdetail

import com.vkoukoutsas.taskmonium.core.model.BucketSize
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.PeriodUsage
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import java.time.LocalDate

sealed interface AppDetailUiState {
    data object Loading : AppDetailUiState

    data class Success(
        val app: TrackedApp,
        val period: UsagePeriod,
        val today: LocalDate,
        val canGoBack: Boolean,
        val canGoForward: Boolean,
        /** This app's chart buckets and stats for [period]. */
        val usage: PeriodUsage,
        /** Sessions overlapping the range, oldest first; only loaded for 24 h / 48 h / Day ([showsSessions]). */
        val sessions: List<UsageSession>,
    ) : AppDetailUiState {
        /** 24 h / 48 h / Day list single sessions; longer periods list one row per day (or month for Year). */
        val showsSessions: Boolean get() = period.bucketSize == BucketSize.HOUR
        val totalMillis: Long get() = usage.stats.totalMillis
        val longestSessionMillis: Long get() = usage.stats.longestSessionMillis
    }
}

sealed interface AppDetailEvent {
    data class SetHidden(val hidden: Boolean) : AppDetailEvent
    data class SelectKind(val kind: PeriodKind) : AppDetailEvent
    data object Previous : AppDetailEvent
    data object Next : AppDetailEvent
    data object GoToNow : AppDetailEvent
    data class SelectPeriod(val period: UsagePeriod) : AppDetailEvent

    /** Screen became visible: re-read the clock (rolling windows, "today") and pull fresh events (RANGE-13). */
    data object Resumed : AppDetailEvent
}
