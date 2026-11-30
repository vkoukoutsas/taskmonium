package com.vkoukoutsas.taskmonium.feature.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

sealed interface GoalsUiState {
    data object Loading : GoalsUiState

    data class Success(
        /** Every rule with today's progress, in creation order. */
        val items: List<RuleProgressItem>,
        val today: LocalDate,
        /** Without usage access nothing can be measured: progress is hidden, never shown as zero (GOAL-01). */
        val hasUsageAccess: Boolean,
        val lastRefreshedAt: Long?,
        /** No successful refresh for a while: today's numbers may be behind. */
        val isStale: Boolean,
    ) : GoalsUiState {
        private val active get() = items.filter { it.progress.status !in INACTIVE }
        val limits: List<RuleProgressItem> get() = active.filter { it.rule.type.isCap }
        val goals: List<RuleProgressItem> get() = active.filter { it.rule.type == RuleType.MIN_GOAL }
        val notToday: List<RuleProgressItem> get() = items.filter { it.progress.status == RuleStatus.NOT_ACTIVE_TODAY }
        val paused: List<RuleProgressItem> get() = items.filter { it.progress.status == RuleStatus.PAUSED }

        /** "2 of 3 limits respected" (GOAL-04 wording). */
        val limitsRespected: Int get() = limits.count { it.progress.status != RuleStatus.EXCEEDED }
        val goalsReached: Int get() = goals.count { it.progress.status == RuleStatus.REACHED }
    }
}

private val INACTIVE = setOf(RuleStatus.PAUSED, RuleStatus.NOT_ACTIVE_TODAY)

sealed interface GoalsEvent {
    data object Resumed : GoalsEvent
    data object Refresh : GoalsEvent
}

/** GOAL-01: today's progress for every goal and limit. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class GoalsViewModel @Inject constructor(
    private val usageRepository: UsageRepository,
    observeRuleProgress: ObserveRuleProgressUseCase,
    observeClock: ObserveClockUseCase,
) : ViewModel() {

    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val hasAccess = MutableStateFlow(usageRepository.hasUsageAccess())
    private var refreshing = false

    val uiState: StateFlow<GoalsUiState> = observeClock(ticks).flatMapLatest { snapshot ->
        combine(
            observeRuleProgress(snapshot),
            hasAccess,
            usageRepository.lastRefreshedAt,
        ) { items, access, lastRefreshed ->
            GoalsUiState.Success(
                items = items,
                today = snapshot.today,
                hasUsageAccess = access,
                lastRefreshedAt = lastRefreshed,
                isStale = lastRefreshed == null || snapshot.nowMillis - lastRefreshed > STALE_AFTER_MILLIS,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoalsUiState.Loading)

    fun onEvent(event: GoalsEvent) {
        when (event) {
            GoalsEvent.Resumed -> {
                ticks.tryEmit(Unit)
                refresh()
            }

            GoalsEvent.Refresh -> refresh()
        }
    }

    private fun refresh() {
        hasAccess.value = usageRepository.hasUsageAccess()
        if (!hasAccess.value || refreshing) return
        refreshing = true
        viewModelScope.launch {
            try {
                if (usageRepository.refresh() == IngestResult.NoUsageAccess) hasAccess.value = false
            } finally {
                refreshing = false
                ticks.tryEmit(Unit)
            }
        }
    }

    companion object {
        /** Same as the usage screen: two missed hourly runs. */
        const val STALE_AFTER_MILLIS = 2 * 60 * 60 * 1000L
    }
}
