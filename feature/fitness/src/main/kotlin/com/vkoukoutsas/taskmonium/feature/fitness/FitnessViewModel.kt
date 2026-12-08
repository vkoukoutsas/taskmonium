package com.vkoukoutsas.taskmonium.feature.fitness

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.domain.ClockSnapshot
import com.vkoukoutsas.taskmonium.core.domain.FitnessPeriodSummary
import com.vkoukoutsas.taskmonium.core.domain.GetFitnessSummaryUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodNavigation
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.domain.RefreshCoordinator
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.model.ActivityCluster
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.ActivitySession
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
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
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject

/**
 * What the chips under the period show: steps, or the time and count of rides. FIT-20 (W1–W3): walks and hikes are
 * still imported and can be goals, but the Fitness tab shows only steps and rides.
 */
enum class FitnessView(val group: ActivityGroup?, @StringRes val label: Int) {
    STEPS(null, R.string.fitness_view_steps),
    CYCLING(ActivityGroup.CYCLING, R.string.fitness_view_cycling),
    ;

    companion object {
        /** The activity groups the Fitness tab shows; its activity list means these, whatever the view. */
        val SHOWN_GROUPS: Set<ActivityGroup> = setOf(ActivityGroup.CYCLING)
    }
}

sealed interface FitnessUiState {
    data object Loading : FitnessUiState

    data class Success(
        val period: UsagePeriod,
        val today: LocalDate,
        val canGoBack: Boolean,
        val canGoForward: Boolean,
        val view: FitnessView,
        val summary: FitnessPeriodSummary,
        val status: FitnessSyncStatus,
        /** Today's progress of the fitness goals. */
        val goals: List<RuleProgressItem>,
        val isSyncing: Boolean,
        /** FIT-19: sessions of this period the user hid; they stay out of [summary] and goals. */
        val hiddenSessions: List<ActivitySession> = emptyList(),
    ) : FitnessUiState {
        val hasData: Boolean get() = summary.firstDataDay != null

        /** FIT-20: the activity list, rides only (walks, hikes and other exercise stay out of the tab). */
        val activities: List<ActivityCluster>
            get() {
                val groups = view.group?.let(::setOf) ?: FitnessView.SHOWN_GROUPS
                return summary.activities.filter { cluster -> groups.any { cluster.type in it.types } }
            }

        /** FIT-19: hidden sessions of the shown activity groups, newest first. */
        val hiddenActivities: List<ActivitySession>
            get() {
                val groups = view.group?.let(::setOf) ?: FitnessView.SHOWN_GROUPS
                return hiddenSessions.filter { session -> groups.any { session.type in it.types } }
            }

        /** Not connected and nothing imported yet: show the connect explainer instead of empty charts. */
        val showsConnect: Boolean get() = !status.connected && !hasData
        val isCurrent: Boolean get() = period.isCurrent(today)
    }
}

sealed interface FitnessEvent {
    data class SelectKind(val kind: PeriodKind) : FitnessEvent
    data object Previous : FitnessEvent
    data object Next : FitnessEvent
    data object GoToNow : FitnessEvent
    data class SelectPeriod(val period: UsagePeriod) : FitnessEvent
    data class SelectView(val view: FitnessView) : FitnessEvent
    data object Refresh : FitnessEvent
    data object Resumed : FitnessEvent

    /** The Health Connect dialog closed. */
    data object PermissionsChanged : FitnessEvent
    data object EnableFitness : FitnessEvent
}

/**
 * FIT-08 / FIT-20: steps and rides for a period, with the same range selector as Screen time. Opening the tab
 * re-reads the Health Connect connection, catches up and starts the history import if something isn't imported yet.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FitnessViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val fitnessRepository: FitnessRepository,
    private val userDataRepository: UserDataRepository,
    private val getFitnessSummary: GetFitnessSummaryUseCase,
    private val observeRuleProgress: ObserveRuleProgressUseCase,
    observeClock: ObserveClockUseCase,
    private val timeSource: TimeSource,
    private val refresher: RefreshCoordinator,
) : ViewModel() {

    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val clock: Flow<ClockSnapshot> = observeClock(ticks)
    private val isSyncing = MutableStateFlow(false)

    private val selection: Flow<Pair<PeriodSelection, WeekFields>> = combine(
        savedStateHandle.getStateFlow<String?>(KEY_SELECTION, null),
        userDataRepository.userPreferences.map { it.weekStart.weekFields(Locale.getDefault()) },
    ) { saved, weekFields -> (PeriodSelection.decode(saved) ?: PeriodSelection(PeriodKind.DAY)) to weekFields }

    private val view = savedStateHandle.getStateFlow(KEY_VIEW, FitnessView.STEPS.name)
        .map { name -> FitnessView.entries.firstOrNull { it.name == name } ?: FitnessView.STEPS }

    val uiState: StateFlow<FitnessUiState> = combine(selection, clock) { (sel, weekFields), snapshot ->
        sel.resolve(snapshot.today, weekFields) to snapshot
    }.flatMapLatest { (period, snapshot) -> state(period, snapshot) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FitnessUiState.Loading)

    private fun state(period: UsagePeriod, snapshot: ClockSnapshot): Flow<FitnessUiState> = combine(
        getFitnessSummary(period, snapshot),
        fitnessRepository.status,
        observeRuleProgress(snapshot).map { items -> items.filter { it.domain == TrackingDomain.FITNESS } },
        view,
        combine(isSyncing, hiddenIn(period, snapshot)) { syncing, hidden -> syncing to hidden },
    ) { summary, status, goals, shownView, (syncing, hidden) ->
        FitnessUiState.Success(
            period = period,
            today = snapshot.today,
            canGoBack = PeriodNavigation.canGoBack(period, summary.firstDataDay),
            canGoForward = PeriodNavigation.canGoForward(period, snapshot.today),
            view = shownView,
            summary = summary,
            status = status,
            goals = goals.filter { it.progress.status !in HIDDEN_GOALS },
            isSyncing = syncing,
            hiddenSessions = hidden,
        )
    }

    private fun hiddenIn(period: UsagePeriod, snapshot: ClockSnapshot): Flow<List<ActivitySession>> {
        val range = period.range(snapshot.nowMillis, snapshot.zone)
        return fitnessRepository.observeHiddenSessions().map { sessions ->
            sessions.filter { it.endMillis > range.fromMillis && it.startMillis < range.toMillis }
        }
    }

    fun onEvent(event: FitnessEvent) {
        val shown = uiState.value as? FitnessUiState.Success
        when (event) {
            is FitnessEvent.SelectKind -> save(
                PeriodSelection.switchKind(event.kind, shown?.period, timeSource.today()),
            )

            FitnessEvent.Previous -> shown?.takeIf { it.canGoBack }?.period?.previous()?.let(::show)

            FitnessEvent.Next -> shown?.takeIf { it.canGoForward }?.period?.next()?.let(::show)

            FitnessEvent.GoToNow -> shown?.let { save(PeriodSelection(it.period.kind)) }

            is FitnessEvent.SelectPeriod -> {
                if (PeriodNavigation.isSelectable(event.period, timeSource.today(), shown?.summary?.firstDataDay)) {
                    show(event.period)
                }
            }

            is FitnessEvent.SelectView -> savedStateHandle[KEY_VIEW] = event.view.name

            FitnessEvent.Refresh, FitnessEvent.PermissionsChanged -> refresh(force = true)

            FitnessEvent.Resumed -> {
                ticks.tryEmit(Unit)
                refresh(force = false)
            }

            FitnessEvent.EnableFitness -> viewModelScope.launch {
                userDataRepository.setFitnessEnabled(true)
                refresh(force = true)
            }
        }
    }

    /** The permissions the "Connect" button asks for. */
    suspend fun permissionsToRequest(): Set<String> = fitnessRepository.permissionsToRequest()

    private fun show(period: UsagePeriod) = save(PeriodSelection.of(period, timeSource.today()))

    private fun save(selection: PeriodSelection) {
        savedStateHandle[KEY_SELECTION] = selection.encode()
    }

    /**
     * Connection first (the user may have changed permissions), then the catch-up and, if needed, the import. SYNC-01:
     * opening the screen reads Health Connect only when the last sync is older than half an hour; pull-to-refresh, a
     * permission change and switching fitness on always read.
     */
    private fun refresh(force: Boolean) {
        if (isSyncing.value) return
        isSyncing.value = true
        viewModelScope.launch {
            try {
                fitnessRepository.refreshConnection()
                val result = refresher.syncFitness(force)
                if (result !is FitnessSyncResult.Unavailable) fitnessRepository.importIfNeeded()
            } finally {
                // ARCH-07: no tick here; synced rows reach the screen through Room's own invalidation.
                isSyncing.value = false
            }
        }
    }

    companion object {
        private const val KEY_SELECTION = "fitness_period"
        private const val KEY_VIEW = "fitness_view"
        private val HIDDEN_GOALS = setOf(RuleStatus.PAUSED, RuleStatus.NOT_ACTIVE_TODAY)

        /** Health Connect needs the user's attention before anything can be shown. */
        fun FitnessSyncStatus.needsHealthConnect(): Boolean = availability != HealthAvailability.AVAILABLE
    }
}
