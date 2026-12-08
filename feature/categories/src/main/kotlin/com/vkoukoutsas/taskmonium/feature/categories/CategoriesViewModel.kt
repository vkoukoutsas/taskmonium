package com.vkoukoutsas.taskmonium.feature.categories

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.domain.ClockSnapshot
import com.vkoukoutsas.taskmonium.core.domain.GetCategoryUsageUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodNavigation
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.domain.RefreshCoordinator
import com.vkoukoutsas.taskmonium.core.domain.distinctByDate
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CategoryUsage
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.DeviceInfo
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale
import javax.inject.Inject

/** DATA-10 (REV-24): whose usage is shown; the chips appear only once another phone was imported. */
data class CategoryDeviceChoice(
    val filter: DeviceFilter = DeviceFilter.ThisPhone,
    val others: List<DeviceInfo> = emptyList(),
) {
    val isShown: Boolean get() = others.isNotEmpty()
}

sealed interface CategoriesUiState {
    data object Loading : CategoriesUiState

    /** Usage access is off (never granted, or revoked in Settings); same state as the Apps view (REV-24). */
    data object NoUsageAccess : CategoriesUiState

    data class Success(
        val period: UsagePeriod,
        val today: LocalDate,
        val canGoBack: Boolean,
        val canGoForward: Boolean,
        val firstRecordedDay: LocalDate?,
        /** Most used first, unused categories after, Uncategorized last (only when it has usage). */
        val groups: List<CategoryUsage>,
        /** DATA-10: the applied device filter and the imported phones it can pick from. */
        val devices: CategoryDeviceChoice = CategoryDeviceChoice(),
        val isRefreshing: Boolean = false,
    ) : CategoriesUiState {
        val totalMillis: Long get() = groups.sumOf { it.foregroundMillis }
        val categories: List<Category> get() = groups.mapNotNull { it.category }
        val isCurrent: Boolean get() = period.isCurrent(today)
    }
}

sealed interface CategoriesEvent {
    data class SelectKind(val kind: PeriodKind) : CategoriesEvent
    data object Previous : CategoriesEvent
    data object Next : CategoriesEvent
    data object GoToNow : CategoriesEvent
    data class SelectPeriod(val period: UsagePeriod) : CategoriesEvent
    data class Create(val name: String, val colorArgb: Long) : CategoriesEvent

    /** DATA-10: this phone, all devices or one imported phone; saved for the next visit, shared with Apps. */
    data class SelectDevices(val filter: DeviceFilter) : CategoriesEvent

    /** Pull-to-refresh and the TalkBack "Refresh" action. */
    data object Refresh : CategoriesEvent

    /** Screen became visible: re-read the clock and pull fresh events (RANGE-13). */
    data object Resumed : CategoriesEvent
}

/** CAT-01: time per category for any period, with the same selector and bounds as the usage screen (RANGE-10). */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CategoriesViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val usageRepository: UsageRepository,
    private val categoryRepository: CategoryRepository,
    private val userDataRepository: UserDataRepository,
    observeClock: ObserveClockUseCase,
    private val timeSource: TimeSource,
    private val refresher: RefreshCoordinator,
) : ViewModel() {

    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val hasAccess = MutableStateFlow(usageRepository.hasUsageAccess())
    private val isRefreshing = MutableStateFlow(false)
    private val clock = observeClock(ticks)

    init {
        viewModelScope.launch { categoryRepository.seedDefaultsIfNeeded() } // CAT-02, once per install
    }

    /**
     * Same as the Apps view (REV-24): without a saved selection the screen opens on the current period of the
     * default kind (the last kind picked on either view).
     */
    private val selection: Flow<Pair<PeriodSelection, WeekFields>> = combine(
        savedStateHandle.getStateFlow<String?>(KEY_SELECTION, null),
        userDataRepository.userPreferences,
    ) { saved, prefs ->
        (PeriodSelection.decode(saved) ?: PeriodSelection(prefs.defaultPeriodKind)) to
            prefs.weekStart.weekFields(Locale.getDefault())
    }

    /** DATA-10: the saved device filter and the imported phones it can pick from. */
    private val devices: Flow<CategoryDeviceChoice> = combine(
        userDataRepository.userPreferences,
        usageRepository.observeOtherDevices(),
    ) { prefs, others -> CategoryDeviceChoice(DeviceFilter.effective(prefs.deviceFilter, others), others) }

    private val baseUiState: Flow<CategoriesUiState> = hasAccess.flatMapLatest { access ->
        if (!access) {
            flowOf(CategoriesUiState.NoUsageAccess)
        } else {
            combine(selection, clock) { (sel, weekFields), snapshot ->
                sel.resolve(snapshot.today, weekFields) to snapshot
            }.distinctByDate().flatMapLatest { (period, snapshot) ->
                devices.flatMapLatest { choice -> state(period, snapshot, choice) }
            }
        }
    }

    val uiState: StateFlow<CategoriesUiState> = combine(baseUiState, isRefreshing) { base, refreshing ->
        if (base is CategoriesUiState.Success) base.copy(isRefreshing = refreshing) else base
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoriesUiState.Loading)

    private fun state(
        period: UsagePeriod,
        snapshot: ClockSnapshot,
        choice: CategoryDeviceChoice,
    ): Flow<CategoriesUiState> {
        val range = period.range(snapshot.nowMillis, snapshot.zone)
        return combine(
            usageRepository.observeAppUsageInRange(range, devices = choice.filter),
            categoryRepository.observeCategories(),
            usageRepository.observeFirstDay(choice.filter),
        ) { apps, categories, firstDay ->
            CategoriesUiState.Success(
                period = period,
                today = snapshot.today,
                canGoBack = PeriodNavigation.canGoBack(period, firstDay),
                canGoForward = PeriodNavigation.canGoForward(period, snapshot.today),
                firstRecordedDay = firstDay,
                groups = GetCategoryUsageUseCase.group(apps, categories),
                devices = choice,
            )
        }
    }

    fun onEvent(event: CategoriesEvent) {
        val shown = uiState.value as? CategoriesUiState.Success
        when (event) {
            is CategoriesEvent.SelectKind -> {
                save(PeriodSelection.switchKind(event.kind, shown?.period, timeSource.today()))
                viewModelScope.launch { userDataRepository.setDefaultPeriodKind(event.kind) } // shared with Apps
            }

            CategoriesEvent.Previous -> shown?.takeIf { it.canGoBack }?.period?.previous()?.let(::show)

            CategoriesEvent.Next -> shown?.takeIf { it.canGoForward }?.period?.next()?.let(::show)

            CategoriesEvent.GoToNow -> shown?.let { save(PeriodSelection(it.period.kind)) }

            is CategoriesEvent.SelectPeriod -> {
                if (PeriodNavigation.isSelectable(event.period, timeSource.today(), shown?.firstRecordedDay)) {
                    show(event.period)
                }
            }

            is CategoriesEvent.Create -> viewModelScope.launch {
                categoryRepository.saveCategory(Category(id = 0, name = event.name, colorArgb = event.colorArgb))
            }

            is CategoriesEvent.SelectDevices -> viewModelScope.launch {
                userDataRepository.setDeviceFilter(event.filter)
            }

            CategoriesEvent.Refresh -> refresh(force = true)

            CategoriesEvent.Resumed -> {
                ticks.tryEmit(Unit)
                refresh(force = false)
            }
        }
    }

    /**
     * Like the Apps view (TRK-13): stored data stays visible whatever the outcome; a revoke switches to
     * NoUsageAccess. Failures are shown on the Apps view. A run that stored data moves lastRefreshedAt, which the
     * clock follows (ARCH-07), so no second tick.
     */
    private fun refresh(force: Boolean) {
        hasAccess.value = usageRepository.hasUsageAccess()
        if (!hasAccess.value || isRefreshing.value) return
        isRefreshing.value = true // synchronously, so two quick events can't start two runs
        viewModelScope.launch {
            try {
                if (refresher.refreshUsage(force) == IngestResult.NoUsageAccess) hasAccess.value = false
            } finally {
                isRefreshing.value = false
            }
        }
    }

    private fun show(period: UsagePeriod) = save(PeriodSelection.of(period, timeSource.today()))

    private fun save(selection: PeriodSelection) {
        savedStateHandle[KEY_SELECTION] = selection.encode()
    }

    private companion object {
        const val KEY_SELECTION = "period_selection"
    }
}
