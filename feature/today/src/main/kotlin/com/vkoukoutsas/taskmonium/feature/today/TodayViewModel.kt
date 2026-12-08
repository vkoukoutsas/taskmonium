package com.vkoukoutsas.taskmonium.feature.today

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.domain.ClockSnapshot
import com.vkoukoutsas.taskmonium.core.domain.EvaluateUsageRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.GetCategoryUsageUseCase
import com.vkoukoutsas.taskmonium.core.domain.GetFitnessSummaryUseCase
import com.vkoukoutsas.taskmonium.core.domain.GetPeriodUsageUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodNavigation
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.domain.RefreshCoordinator
import com.vkoukoutsas.taskmonium.core.model.BucketSize
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TodayViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val usageRepository: UsageRepository,
    private val userDataRepository: UserDataRepository,
    private val getPeriodUsage: GetPeriodUsageUseCase,
    private val evaluateRules: EvaluateUsageRulesUseCase,
    observeClock: ObserveClockUseCase,
    private val timeSource: TimeSource,
    private val categoryRepository: CategoryRepository,
    private val fitnessRepository: FitnessRepository,
    private val getFitnessSummary: GetFitnessSummaryUseCase,
    private val refresher: RefreshCoordinator,
) : ViewModel() {

    /**
     * The selection survives rotation and process death (one encoded value in SavedStateHandle). Without one, the
     * screen opens on Today (TODAY-06: the timeframe dropdown defaults to Today).
     */
    private val selection: Flow<Pair<PeriodSelection, WeekFields>> = combine(
        savedStateHandle.getStateFlow<String?>(KEY_SELECTION, null),
        userDataRepository.userPreferences,
    ) { saved, prefs ->
        val selection = PeriodSelection.decode(saved) ?: PeriodSelection(PeriodKind.DAY)
        selection to prefs.weekStart.weekFields(Locale.getDefault())
    }

    private val hasAccess = MutableStateFlow(usageRepository.hasUsageAccess())
    private val isRefreshing = MutableStateFlow(false)
    private val lastAttemptFailed = MutableStateFlow(false)
    private val searchQuery = MutableStateFlow("")
    private val sortOrder = MutableStateFlow(AppSortOrder.TIME)
    private val selectedBucketIndex = MutableStateFlow<Int?>(null)

    /** Resume and finished refreshes (also failed or empty ones) re-read the clock (RANGE-13). */
    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Shared clock: resume, refresh, successful ingestion (UI or worker) and local midnight. */
    private val clock: Flow<ClockSnapshot> = observeClock(ticks)

    private val baseUiState: Flow<TodayUiState> = hasAccess.flatMapLatest { access ->
        if (!access) {
            flowOf(TodayUiState.NoUsageAccess)
        } else {
            combine(selection, clock, devices) { (sel, weekFields), snapshot, choice ->
                Triple(sel.resolve(snapshot.today, weekFields), snapshot, choice)
            }.flatMapLatest { (period, snapshot, choice) -> state(period, snapshot, choice) }
        }
    }

    val uiState: StateFlow<TodayUiState> = combine(
        baseUiState,
        searchQuery,
        sortOrder,
        selectedBucketIndex,
    ) { base, query, sort, selectedBar ->
        if (base is TodayUiState.Success) {
            base.copy(
                searchQuery = query,
                sortOrder = sort,
                selectedBucketIndex = selectedBar?.takeIf { it in base.usage.buckets.indices },
            )
        } else {
            base
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState.Loading)

    /** DATA-10: the saved device filter and the imported phones it can pick from. */
    private val devices: Flow<DeviceChoice> = combine(
        userDataRepository.userPreferences,
        usageRepository.observeOtherDevices(),
    ) { prefs, others -> DeviceChoice(DeviceFilter.effective(prefs.deviceFilter, others), others) }

    /** Everything in one render comes from [snapshot]: range, buckets, "today", bounds and staleness. */
    private fun state(period: UsagePeriod, snapshot: ClockSnapshot, choice: DeviceChoice): Flow<TodayUiState> = combine(
        combine(
            getPeriodUsage(period, clock = snapshot, devices = choice.filter),
            // TODAY-06: the donut and its list, hidden apps included (they go under Other).
            combine(
                usageRepository.observeAppUsageInRange(
                    period.range(snapshot.nowMillis, snapshot.zone),
                    includeExcluded = true,
                    devices = choice.filter,
                ),
                categoryRepository.observeCategories(),
            ) { apps, categories -> GetCategoryUsageUseCase.breakdown(apps, categories) },
            fitnessToday(period, snapshot),
            ::Triple,
        ),
        isRefreshing,
        lastAttemptFailed,
        usageRepository.lastRefreshedAt,
        evaluateRules(snapshot), // GOAL-04/05: today's goals and limits
    ) { (usage, breakdown, fitness), refreshing, failed, lastSuccess, rules ->
        val today = snapshot.today
        TodayUiState.Success(
            period = period,
            today = today,
            canGoBack = PeriodNavigation.canGoBack(period, usage.firstRecordedDay),
            canGoForward = PeriodNavigation.canGoForward(period, today),
            usage = usage,
            isRefreshing = refreshing,
            refreshStatus = RefreshStatus(
                lastSuccessAt = lastSuccess,
                lastAttemptFailed = failed,
                isStale = lastSuccess == null || snapshot.nowMillis - lastSuccess > STALE_AFTER_MILLIS,
            ),
            rules = rules,
            breakdown = breakdown,
            devices = choice,
            fitness = fitness,
        )
    }

    /** FIT-18: read only for the current Day and while fitness is on; Health Connect is not touched from here. */
    private fun fitnessToday(period: UsagePeriod, snapshot: ClockSnapshot): Flow<FitnessToday?> =
        if (period != UsagePeriod.Day(snapshot.today)) {
            flowOf(null)
        } else {
            fitnessRepository.status.map { it.enabled }.distinctUntilChanged().flatMapLatest { enabled ->
                if (enabled) getFitnessSummary(period, snapshot).map(FitnessToday::of) else flowOf(null)
            }
        }

    @Suppress("CyclomaticComplexMethod") // one branch per UI event
    fun onEvent(event: TodayEvent) {
        val shown = uiState.value as? TodayUiState.Success
        when (event) {
            is TodayEvent.SelectKind -> {
                selectedBucketIndex.value = null
                save(PeriodSelection.switchKind(event.kind, shown?.period, timeSource.today()))
                viewModelScope.launch { userDataRepository.setDefaultPeriodKind(event.kind) }
            }

            TodayEvent.Previous -> shown?.takeIf { it.canGoBack }?.period?.previous()?.let(::show)

            TodayEvent.Next -> shown?.takeIf { it.canGoForward }?.period?.next()?.let(::show)

            TodayEvent.GoToNow -> shown?.let {
                selectedBucketIndex.value = null
                save(PeriodSelection(it.period.kind))
            }

            is TodayEvent.SelectPeriod -> {
                val firstDay = shown?.usage?.firstRecordedDay
                if (PeriodNavigation.isSelectable(event.period, timeSource.today(), firstDay)) show(event.period)
            }

            TodayEvent.Refresh -> refresh(force = true)

            is TodayEvent.SelectDevices -> {
                selectedBucketIndex.value = null
                viewModelScope.launch { userDataRepository.setDeviceFilter(event.filter) }
            }

            TodayEvent.Resumed -> {
                ticks.tryEmit(Unit) // rolling windows and "today" move right away, before the refresh finishes
                refresh(force = false)
            }

            is TodayEvent.SearchQueryChanged -> searchQuery.value = event.query

            is TodayEvent.SelectSortOrder -> sortOrder.value = event.sortOrder

            is TodayEvent.SelectBucket -> {
                selectedBucketIndex.value = nextSelectedBucket(shown, event.index)
            }

            is TodayEvent.DrillIntoBucket -> {
                drillTargetDay(shown, event.index)?.let(::show)
            }
        }
    }

    private fun nextSelectedBucket(shown: TodayUiState.Success?, index: Int?): Int? = when {
        index == null -> null
        shown == null || index !in shown.usage.buckets.indices -> null
        selectedBucketIndex.value == index -> null
        else -> index
    }

    private fun drillTargetDay(shown: TodayUiState.Success?, index: Int): UsagePeriod.Day? =
        shown?.takeIf { it.period.bucketSize == BucketSize.DAY }
            ?.usage?.buckets?.getOrNull(index)
            ?.let { bucket -> UsagePeriod.Day(bucket.bucket.start.toLocalDate()) }
            ?.takeIf { PeriodNavigation.isSelectable(it, timeSource.today(), shown.usage.firstRecordedDay) }

    private fun show(period: UsagePeriod) {
        selectedBucketIndex.value = null
        save(PeriodSelection.of(period, timeSource.today()))
    }

    private fun save(selection: PeriodSelection) {
        savedStateHandle[KEY_SELECTION] = selection.encode()
    }

    /**
     * TRK-13: stored data stays visible whatever the outcome. A failure is shown with Retry, a revoke switches to the
     * NoUsageAccess state. Cancellation (screen gone) propagates from refresh(); the finally block still resets.
     */
    private fun refresh(force: Boolean) {
        hasAccess.value = usageRepository.hasUsageAccess()
        if (!hasAccess.value || isRefreshing.value) return
        isRefreshing.value = true // synchronously, so two quick events can't start two runs
        viewModelScope.launch {
            try {
                // SYNC-01: opening reads only when the last read is older than two minutes; pull-to-refresh always.
                when (refresher.refreshUsage(force)) {
                    is IngestResult.Success, IngestResult.NothingNew -> lastAttemptFailed.value = false
                    IngestResult.NoUsageAccess -> hasAccess.value = false
                    is IngestResult.Failed -> lastAttemptFailed.value = true
                }
            } finally {
                // ARCH-07: no tick here; a run that stored data moves lastRefreshedAt, which the clock follows.
                isRefreshing.value = false
            }
        }
    }

    companion object {
        private const val KEY_SELECTION = "period_selection"

        /** The worker runs hourly; two missed runs in a row are worth telling the user about. */
        const val STALE_AFTER_MILLIS = 2 * 60 * 60 * 1000L
    }
}
