package com.vkoukoutsas.taskmonium.feature.today

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.domain.GetPeriodUsageUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodNavigation
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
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
    private val timeSource: TimeSource,
) : ViewModel() {

    /**
     * The selection survives rotation and process death (one encoded value in SavedStateHandle). Without one, the
     * screen opens on the current period of the default kind from DataStore (the last kind picked).
     */
    private val selection: Flow<Pair<PeriodSelection, WeekFields>> = combine(
        savedStateHandle.getStateFlow<String?>(KEY_SELECTION, null),
        userDataRepository.userPreferences,
    ) { saved, prefs ->
        val selection = PeriodSelection.decode(saved) ?: PeriodSelection(prefs.defaultPeriodKind)
        selection to prefs.weekStart.weekFields(Locale.getDefault())
    }

    private val hasAccess = MutableStateFlow(usageRepository.hasUsageAccess())
    private val isRefreshing = MutableStateFlow(false)
    private val lastAttemptFailed = MutableStateFlow(false)

    /** Bumped after each refresh: re-resolves "now" so rolling windows and "Today" move with the clock. */
    private val refreshes = MutableStateFlow(0)

    private val refreshStatus: Flow<RefreshStatus> =
        combine(usageRepository.lastRefreshedAt, lastAttemptFailed, refreshes) { lastSuccess, failed, _ ->
            RefreshStatus(
                lastSuccessAt = lastSuccess,
                lastAttemptFailed = failed,
                isStale = lastSuccess == null || timeSource.nowMillis() - lastSuccess > STALE_AFTER_MILLIS,
            )
        }

    val uiState: StateFlow<TodayUiState> = hasAccess.flatMapLatest { access ->
        if (!access) {
            flowOf(TodayUiState.NoUsageAccess)
        } else {
            combine(selection, refreshes) { (sel, weekFields), _ -> sel.resolve(timeSource.today(), weekFields) }
                .flatMapLatest { period ->
                    combine(getPeriodUsage(period), isRefreshing, refreshStatus) { usage, refreshing, status ->
                        val today = timeSource.today()
                        TodayUiState.Success(
                            period = period,
                            today = today,
                            canGoBack = PeriodNavigation.canGoBack(period, usage.firstRecordedDay),
                            canGoForward = PeriodNavigation.canGoForward(period, today),
                            usage = usage,
                            isRefreshing = refreshing,
                            refreshStatus = status,
                        )
                    }
                }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState.Loading)

    fun onEvent(event: TodayEvent) {
        val shown = uiState.value as? TodayUiState.Success
        when (event) {
            is TodayEvent.SelectKind -> {
                save(PeriodSelection.switchKind(event.kind, shown?.period, timeSource.today()))
                viewModelScope.launch { userDataRepository.setDefaultPeriodKind(event.kind) }
            }

            TodayEvent.Previous -> shown?.takeIf { it.canGoBack }?.period?.previous()?.let(::show)

            TodayEvent.Next -> shown?.takeIf { it.canGoForward }?.period?.next()?.let(::show)

            TodayEvent.GoToNow -> shown?.let { save(PeriodSelection(it.period.kind)) }

            is TodayEvent.SelectPeriod -> {
                val firstDay = shown?.usage?.firstRecordedDay
                if (PeriodNavigation.isSelectable(event.period, timeSource.today(), firstDay)) show(event.period)
            }

            TodayEvent.Refresh, TodayEvent.Resumed -> refresh()
        }
    }

    private fun show(period: UsagePeriod) = save(PeriodSelection.of(period, timeSource.today()))

    private fun save(selection: PeriodSelection) {
        savedStateHandle[KEY_SELECTION] = selection.encode()
    }

    /**
     * TRK-13: stored data stays visible whatever the outcome. A failure is shown with Retry, a revoke switches to the
     * NoUsageAccess state. Cancellation (screen gone) propagates from refresh(); the finally block still resets.
     */
    private fun refresh() {
        hasAccess.value = usageRepository.hasUsageAccess()
        if (!hasAccess.value || isRefreshing.value) return
        isRefreshing.value = true // synchronously, so two quick events can't start two runs
        viewModelScope.launch {
            try {
                when (usageRepository.refresh()) {
                    is IngestResult.Success, IngestResult.NothingNew -> lastAttemptFailed.value = false
                    IngestResult.NoUsageAccess -> hasAccess.value = false
                    is IngestResult.Failed -> lastAttemptFailed.value = true
                }
            } finally {
                isRefreshing.value = false
                refreshes.update { it + 1 }
            }
        }
    }

    companion object {
        private const val KEY_SELECTION = "period_selection"

        /** The worker runs hourly; two missed runs in a row are worth telling the user about. */
        const val STALE_AFTER_MILLIS = 2 * 60 * 60 * 1000L
    }
}
