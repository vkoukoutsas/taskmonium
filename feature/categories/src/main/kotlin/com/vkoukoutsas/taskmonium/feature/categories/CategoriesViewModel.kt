package com.vkoukoutsas.taskmonium.feature.categories

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.domain.GetCategoryUsageUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodNavigation
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.domain.distinctByDate
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CategoryUsage
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject

sealed interface CategoriesUiState {
    data object Loading : CategoriesUiState

    data class Success(
        val period: UsagePeriod,
        val today: LocalDate,
        val canGoBack: Boolean,
        val canGoForward: Boolean,
        val firstRecordedDay: LocalDate?,
        /** Most used first, unused categories after, Uncategorized last (only when it has usage). */
        val groups: List<CategoryUsage>,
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
    userDataRepository: UserDataRepository,
    private val getCategoryUsage: GetCategoryUsageUseCase,
    observeClock: ObserveClockUseCase,
    private val timeSource: TimeSource,
) : ViewModel() {

    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    init {
        viewModelScope.launch { categoryRepository.seedDefaultsIfNeeded() } // CAT-02, once per install
    }

    val uiState: StateFlow<CategoriesUiState> = combine(
        savedStateHandle.getStateFlow<String?>(KEY_SELECTION, null),
        userDataRepository.userPreferences,
        observeClock(ticks),
    ) { saved, prefs, snapshot ->
        val selection = PeriodSelection.decode(saved) ?: PeriodSelection(PeriodKind.DAY)
        selection.resolve(snapshot.today, prefs.weekStart.weekFields(Locale.getDefault())) to snapshot
    }.distinctByDate().flatMapLatest { (period, snapshot) ->
        combine(
            getCategoryUsage(period.range(snapshot.nowMillis, snapshot.zone)),
            usageRepository.observeFirstDay(),
        ) { groups, firstDay ->
            CategoriesUiState.Success(
                period = period,
                today = snapshot.today,
                canGoBack = PeriodNavigation.canGoBack(period, firstDay),
                canGoForward = PeriodNavigation.canGoForward(period, snapshot.today),
                firstRecordedDay = firstDay,
                groups = groups,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoriesUiState.Loading)

    fun onEvent(event: CategoriesEvent) {
        val shown = uiState.value as? CategoriesUiState.Success
        when (event) {
            is CategoriesEvent.SelectKind -> save(
                PeriodSelection.switchKind(event.kind, shown?.period, timeSource.today()),
            )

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

            CategoriesEvent.Resumed -> {
                ticks.tryEmit(Unit)
                // Failures are shown on Today (TRK-13); stored data stays. A run that stored data moves
                // lastRefreshedAt, which the clock follows (ARCH-07), so no second tick.
                viewModelScope.launch { usageRepository.refresh() }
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
