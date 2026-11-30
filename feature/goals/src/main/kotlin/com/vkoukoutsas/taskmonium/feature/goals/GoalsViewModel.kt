package com.vkoukoutsas.taskmonium.feature.goals

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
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
        /** Every rule of both areas with today's progress, in the user's order (GOAL-15), new ones last. */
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
        /** GOAL-15: rule uids in the user's order; empty until the user reorders. */
        val order: List<String> = emptyList(),
        /** GOAL-15: the reorder list is shown instead of tiles and sections. */
        val reordering: Boolean = false,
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

        /** GOAL-15: the user has put this tab's rules in an order of their own. */
        val hasUserOrder: Boolean get() = items.any { it.rule.uid in order }

        /**
         * GOAL-14: the ring at the top: the first running rule in the user's order (creation order until the user
         * reorders). Null when nothing runs today.
         */
        val hero: RuleProgressItem? get() = items.firstOrNull { it.progress.status !in INACTIVE }

        /**
         * GOAL-13 / GOAL-16: every other rule of the tab as a tile, goals and limits mixed: in the user's order when
         * set (GOAL-15), otherwise most urgent first.
         */
        val tiles: List<RuleProgressItem>
            get() = items.filter { it != hero }.let { if (hasUserOrder) it else tileOrder(it) }
    }
}

/** GOAL-15: [items] in [order] (rule uids); rules not in it (new ones) follow in creation order. Stable. */
internal fun applyUserOrder(items: List<RuleProgressItem>, order: List<String>): List<RuleProgressItem> {
    if (order.isEmpty()) return items
    val position = order.withIndex().associate { (index, uid) -> uid to index }
    return items.sortedBy { position[it.rule.uid] ?: Int.MAX_VALUE }
}

private val INACTIVE = setOf(RuleStatus.PAUSED, RuleStatus.NOT_ACTIVE_TODAY)

/**
 * GOAL-16: over a limit, near a limit, goals in progress, limits on track, reached goals, then not active today and
 * paused. Stable, so rules with the same urgency keep creation order.
 */
internal fun tileOrder(items: List<RuleProgressItem>): List<RuleProgressItem> = items.sortedBy { item ->
    when (item.progress.status) {
        RuleStatus.EXCEEDED -> Urgency.OVER
        RuleStatus.WARNING -> Urgency.NEAR
        RuleStatus.ON_TRACK -> if (item.rule.type == RuleType.MIN_GOAL) Urgency.GOAL_TO_DO else Urgency.LIMIT_FINE
        RuleStatus.REACHED -> Urgency.REACHED
        RuleStatus.NOT_ACTIVE_TODAY -> Urgency.NOT_TODAY
        RuleStatus.PAUSED -> Urgency.PAUSED
    }
}

/** Most urgent first; the declaration order is the tile order. */
private enum class Urgency { OVER, NEAR, GOAL_TO_DO, LIMIT_FINE, REACHED, NOT_TODAY, PAUSED }

sealed interface GoalsEvent {
    data object Resumed : GoalsEvent
    data object Refresh : GoalsEvent
    data class SelectDomain(val domain: TrackingDomain) : GoalsEvent

    /** GOAL-15: show or leave the reorder list of the shown tab. */
    data class SetReordering(val reordering: Boolean) : GoalsEvent

    /** GOAL-15: the shown tab's rules in their new order, top first. Saved right away. */
    data class SaveOrder(val ruleIds: List<Long>) : GoalsEvent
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
    private val ruleRepository: UsageRuleRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val hasAccess = MutableStateFlow(usageRepository.hasUsageAccess())
    private val reordering = MutableStateFlow(false)
    private var refreshing = false

    private val domain = savedStateHandle.getStateFlow<String?>(KEY_DOMAIN, null).map { name ->
        TrackingDomain.entries.firstOrNull { it.name == name } ?: TrackingDomain.SCREEN_TIME
    }

    val uiState: StateFlow<GoalsUiState> = observeClock(ticks).flatMapLatest { snapshot ->
        combine(
            observeRuleProgress(snapshot),
            combine(hasAccess, usageRepository.lastRefreshedAt, ::Pair),
            fitnessRepository.status,
            combine(domain, ruleRepository.observeRuleOrder(), reordering, ::Triple),
        ) { items, (access, lastRefreshed), fitness, (shown, order, reorder) ->
            GoalsUiState.Success(
                allItems = applyUserOrder(items, order),
                order = order,
                reordering = reorder,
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

            is GoalsEvent.SelectDomain -> {
                reordering.value = false
                savedStateHandle[KEY_DOMAIN] = event.domain.name
            }

            is GoalsEvent.SetReordering -> reordering.value = event.reordering

            is GoalsEvent.SaveOrder -> saveOrder(event.ruleIds)
        }
    }

    /** The tab's new order first, then the other tab's rules in their current order, so both tabs keep theirs. */
    private fun saveOrder(ruleIds: List<Long>) {
        val state = uiState.value as? GoalsUiState.Success ?: return
        val byId = state.allItems.associateBy { it.rule.id }
        val moved = ruleIds.mapNotNull { byId[it]?.rule?.uid }
        val others = state.allItems.map { it.rule.uid }.filterNot { it in moved }
        viewModelScope.launch { ruleRepository.setRuleOrder((moved + others).filter { it.isNotBlank() }) }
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
