package com.vkoukoutsas.taskmonium.feature.appdetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.domain.GetPeriodUsageUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodNavigation
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.model.BucketSize
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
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
    userDataRepository: UserDataRepository,
    private val getPeriodUsage: GetPeriodUsageUseCase,
    private val timeSource: TimeSource,
) : ViewModel() {

    // Type-safe navigation stores AppDetailRoute's properties in SavedStateHandle under their names.
    // Reading them directly (instead of toRoute()) keeps this ViewModel unit-testable without Robolectric.
    // The selector writes back to KEY_PERIOD, so the chosen range also survives process death.
    private val packageName: String = checkNotNull(savedStateHandle[KEY_PACKAGE])

    val uiState: StateFlow<AppDetailUiState> = combine(
        savedStateHandle.getStateFlow<String?>(KEY_PERIOD, null),
        userDataRepository.userPreferences,
    ) { saved, prefs ->
        val selection = PeriodSelection.decode(saved) ?: PeriodSelection(PeriodKind.DAY)
        selection.resolve(timeSource.today(), prefs.weekStart.weekFields(Locale.getDefault()))
    }.flatMapLatest { period ->
        val now = timeSource.nowMillis()
        val sessions = if (period.bucketSize == BucketSize.HOUR) {
            usageRepository.observeSessionsInRange(period.range(now, timeSource.zone()), packageName)
        } else {
            flowOf(emptyList())
        }
        combine(
            appRepository.observeApp(packageName),
            getPeriodUsage(period, packageName, now),
            sessions,
        ) { app, usage, sessionList ->
            val today = timeSource.today()
            AppDetailUiState.Success(
                app = app ?: TrackedApp(packageName = packageName, label = packageName),
                period = period,
                today = today,
                canGoBack = PeriodNavigation.canGoBack(period, usage.firstRecordedDay),
                canGoForward = PeriodNavigation.canGoForward(period, today),
                usage = usage,
                sessions = sessionList,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppDetailUiState.Loading)

    fun onEvent(event: AppDetailEvent) {
        val shown = uiState.value as? AppDetailUiState.Success
        when (event) {
            is AppDetailEvent.SetHidden -> viewModelScope.launch {
                appRepository.setExcluded(packageName, event.hidden)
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
        }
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
