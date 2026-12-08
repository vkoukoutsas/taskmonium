package com.vkoukoutsas.taskmonium.feature.appdetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.TrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.domain.GetPeriodUsageUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodNavigation
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.domain.RefreshCoordinator
import com.vkoukoutsas.taskmonium.core.model.BucketSize
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.TrackingMode
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AppDetailViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val usageRepository: UsageRepository,
    private val appRepository: AppRepository,
    private val categoryRepository: CategoryRepository,
    userDataRepository: UserDataRepository,
    private val getPeriodUsage: GetPeriodUsageUseCase,
    private val observeRuleProgress: ObserveRuleProgressUseCase,
    observeClock: ObserveClockUseCase,
    private val timeSource: TimeSource,
    private val trackingPolicies: TrackingPolicyRepository,
    private val refresher: RefreshCoordinator,
) : ViewModel() {

    // Type-safe navigation stores AppDetailRoute's properties in SavedStateHandle under their names.
    // Reading them directly (instead of toRoute()) keeps this ViewModel unit-testable without Robolectric.
    // The selector writes back to KEY_PERIOD, so the chosen range also survives process death.
    private val packageName: String = checkNotNull(savedStateHandle[KEY_PACKAGE])

    /** Resume and finished refreshes re-read the clock (RANGE-13). */
    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val uiState: StateFlow<AppDetailUiState> = combine(
        savedStateHandle.getStateFlow<String?>(KEY_PERIOD, null),
        userDataRepository.userPreferences,
        observeClock(ticks),
        usageRepository.observeOtherDevices(),
    ) { saved, prefs, snapshot, others ->
        val selection = PeriodSelection.decode(saved) ?: PeriodSelection(PeriodKind.DAY)
        val period = selection.resolve(snapshot.today, prefs.weekStart.weekFields(Locale.getDefault()))
        Triple(period, snapshot, DeviceFilter.effective(prefs.deviceFilter, others)) // DATA-10: as on Today
    }.flatMapLatest { (period, snapshot, devices) ->
        // Chart, totals and session rows all use the same snapshot, so the list matches the chart.
        val sessions = if (period.bucketSize == BucketSize.HOUR) {
            val range = period.range(snapshot.nowMillis, snapshot.zone)
            usageRepository.observeSessionsInRange(range, packageName, devices)
        } else {
            flowOf(emptyList())
        }
        combine(
            appRepository.observeApp(packageName),
            getPeriodUsage(period, packageName, snapshot, devices),
            sessions,
            categoryRepository.observeCategories(),
            observeRuleProgress(snapshot), // DET-05: always today, whatever period is shown
        ) { app, usage, sessionList, categories, rules ->
            val today = snapshot.today
            val shownApp = app ?: TrackedApp(packageName = packageName, label = packageName)
            AppDetailUiState.Success(
                app = shownApp,
                period = period,
                today = today,
                canGoBack = PeriodNavigation.canGoBack(period, usage.firstRecordedDay),
                canGoForward = PeriodNavigation.canGoForward(period, today),
                usage = usage,
                sessions = sessionList,
                categories = categories,
                rules = rules.filter { it.rule.target.appliesTo(shownApp) },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppDetailUiState.Loading)

    /** DNT-03: this app's tracking policy; null when it never had one. */
    val trackingMode: StateFlow<TrackingMode?> = trackingPolicies.observePolicies()
        .map { list -> list.firstOrNull { it.packageName == packageName }?.mode }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val stopState = MutableStateFlow(StopTrackingState.IDLE)
    val stopTracking: StateFlow<StopTrackingState> = stopState.asStateFlow()

    fun onEvent(event: AppDetailEvent) {
        val shown = uiState.value as? AppDetailUiState.Success
        when (event) {
            is AppDetailEvent.SetHidden -> viewModelScope.launch {
                appRepository.setExcluded(packageName, event.hidden)
            }

            is AppDetailEvent.SetCategory -> viewModelScope.launch {
                appRepository.setCategory(packageName, event.categoryId)
            }

            is AppDetailEvent.CreateCategory -> viewModelScope.launch {
                val id = categoryRepository.saveCategory(
                    Category(id = 0, name = event.name, colorArgb = event.colorArgb),
                )
                appRepository.setCategory(packageName, id)
            }

            is AppDetailEvent.SelectKind -> save(
                PeriodSelection.switchKind(event.kind, shown?.period, timeSource.today()),
            )

            AppDetailEvent.Previous -> shown?.takeIf { it.canGoBack }?.period?.previous()?.let(::show)

            AppDetailEvent.Next -> shown?.takeIf { it.canGoForward }?.period?.next()?.let(::show)

            AppDetailEvent.GoToNow -> shown?.let { save(PeriodSelection(it.period.kind)) }

            is AppDetailEvent.SelectPeriod -> {
                val firstDay = shown?.usage?.firstRecordedDay
                if (PeriodNavigation.isSelectable(event.period, timeSource.today(), firstDay)) show(event.period)
            }

            is AppDetailEvent.StopTracking -> stop(event.keepTotals)

            AppDetailEvent.TrackAgain -> viewModelScope.launch { trackingPolicies.trackAgain(packageName) }

            AppDetailEvent.Resumed -> {
                ticks.tryEmit(Unit)
                // Pull new events too: Today, below in the back stack, doesn't resume while this screen is shown.
                // Failures are shown on Today (TRK-13); here stored data simply stays. A run that stored data moves
                // lastRefreshedAt, which the clock follows (ARCH-07), so no second tick.
                viewModelScope.launch { refresher.refreshUsage() } // SYNC-01: throttled to one read per two minutes
            }
        }
    }

    /** One transaction: on failure nothing was changed and the screen says so. */
    private fun stop(keepTotals: Boolean) {
        if (stopState.value == StopTrackingState.WORKING) return
        stopState.value = StopTrackingState.WORKING
        viewModelScope.launch {
            val result = runCatching {
                if (keepTotals) {
                    trackingPolicies.keepDailyTotals(
                        packageName,
                    )
                } else {
                    trackingPolicies.eraseAndExclude(packageName)
                }
            }
            stopState.value = if (result.isSuccess) StopTrackingState.DONE else StopTrackingState.FAILED
        }
    }

    /** The failure was shown. */
    fun onStopFailureShown() {
        if (stopState.value == StopTrackingState.FAILED) stopState.value = StopTrackingState.IDLE
    }

    private fun show(period: UsagePeriod) = save(PeriodSelection.of(period, timeSource.today()))

    private fun save(selection: PeriodSelection) {
        savedStateHandle[KEY_PERIOD] = selection.encode()
    }

    private companion object {
        const val KEY_PACKAGE = "packageName"
        const val KEY_PERIOD = "period"
    }
}
