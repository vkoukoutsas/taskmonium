package com.vkoukoutsas.taskmonium.feature.goals

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

sealed interface GoalsUiState {
    data object Loading : GoalsUiState

    data class Success(
        /** Every rule of both areas with today's progress, in creation order. */
        val allItems: List<RuleProgressItem>,
        val today: LocalDate,
        /** The tab shown: Screen time or Fitness (FIT-13). */
        val domain: TrackingDomain,
        /** Without usage access nothing can be measured: progress is hidden, never shown as zero (GOAL-01). */
        val hasUsageAccess: Boolean,
        val lastRefreshedAt: Long?,
        /** No successful refresh for a while: today's numbers may be behind. */
        val isStale: Boolean,
        val fitness: FitnessSyncStatus? = null,
    ) : GoalsUiState {
        /** The rules of the shown tab. */
        val items: List<RuleProgressItem> get() = allItems.filter { it.domain == domain }

        /** Fitness turned on: the Screen time | Fitness tabs are shown. */
        val showsDomainTabs: Boolean get() = fitness?.enabled == true

        /** Screen time is measured with usage access; fitness when Health Connect is connected or data exists. */
        val measured: Boolean
            get() = if (domain == TrackingDomain.SCREEN_TIME) hasUsageAccess else fitness?.connected != false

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
    data class SelectDomain(val domain: TrackingDomain) : GoalsEvent
}

/**
 * GOAL-01 / FIT-13: today's progress for every goal and limit, split into Screen time and Fitness. The tab shown is
 * kept in SavedStateHandle; [KEY_DOMAIN] from the route (a notification tap) picks the first one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class GoalsViewModel @Inject constructor(
    private val usageRepository: UsageRepository,
    observeRuleProgress: ObserveRuleProgressUseCase,
    observeClock: ObserveClockUseCase,
    private val fitnessRepository: FitnessRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val hasAccess = MutableStateFlow(usageRepository.hasUsageAccess())
    private var refreshing = false

    private val domain = savedStateHandle.getStateFlow<String?>(KEY_DOMAIN, null).map { name ->
        TrackingDomain.entries.firstOrNull { it.name == name } ?: TrackingDomain.SCREEN_TIME
    }

    val uiState: StateFlow<GoalsUiState> = observeClock(ticks).flatMapLatest { snapshot ->
        combine(
            observeRuleProgress(snapshot),
            combine(hasAccess, usageRepository.lastRefreshedAt, ::Pair),
            fitnessRepository.status,
            domain,
        ) { items, (access, lastRefreshed), fitness, shown ->
            GoalsUiState.Success(
                allItems = items,
                today = snapshot.today,
                domain = if (fitness.enabled) shown else TrackingDomain.SCREEN_TIME,
                hasUsageAccess = access,
                lastRefreshedAt = lastRefreshed,
                isStale = lastRefreshed == null || snapshot.nowMillis - lastRefreshed > STALE_AFTER_MILLIS,
                fitness = fitness,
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

            is GoalsEvent.SelectDomain -> savedStateHandle[KEY_DOMAIN] = event.domain.name
        }
    }

    private fun refresh() {
        hasAccess.value = usageRepository.hasUsageAccess()
        if (refreshing) return
        refreshing = true
        viewModelScope.launch {
            try {
                if (hasAccess.value && usageRepository.refresh() == IngestResult.NoUsageAccess) hasAccess.value = false
                fitnessRepository.refreshConnection()
                fitnessRepository.sync()
            } finally {
                refreshing = false
                ticks.tryEmit(Unit)
            }
        }
    }

    companion object {
        /** Same as the usage screen: two missed hourly runs. */
        const val STALE_AFTER_MILLIS = 2 * 60 * 60 * 1000L

        /** Route argument and saved tab: SCREEN_TIME or FITNESS. */
        const val KEY_DOMAIN = "domain"
    }
}
