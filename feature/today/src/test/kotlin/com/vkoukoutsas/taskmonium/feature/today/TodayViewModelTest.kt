package com.vkoukoutsas.taskmonium.feature.today

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.domain.GetPeriodUsageUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.data.TestData
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

class TodayViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val today = TestData.today // Monday 30 Nov 2026
    private val zone = ZoneId.of("UTC")
    private val usage = TestUsageRepository()
    private val prefs = TestUserDataRepository()
    private val time = object : TimeSource {
        override fun nowMillis() = today.atTime(15, 0).atZone(zone()).toInstant().toEpochMilli()
        override fun zone(): ZoneId = this@TodayViewModelTest.zone
    }

    private fun viewModel(handle: SavedStateHandle = SavedStateHandle()) =
        TodayViewModel(handle, usage, prefs, GetPeriodUsageUseCase(usage, time), time)

    private fun session(day: LocalDate, minutes: Int): UsageSession {
        val start = day.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        return UsageSession("com.chat", start, start + minutes * 60_000L, day)
    }

    @Test
    fun `opens on today's day view by default`() = runTest {
        usage.setSessions(listOf(session(today, 30)))
        viewModel().uiState.test {
            val state = awaitItem() as TodayUiState.Success
            assertThat(state.period).isEqualTo(UsagePeriod.Day(today))
            assertThat(state.isCurrent).isTrue()
            assertThat(state.usage.stats.totalMillis).isEqualTo(30 * 60_000L)
            assertThat(state.usage.stats.isPartial).isTrue()
            assertThat(state.usage.buckets).hasSize(24)
            assertThat(state.canGoForward).isFalse()
        }
    }

    @Test
    fun `without usage access shows NoUsageAccess`() = runTest {
        usage.usageAccess = false
        viewModel().uiState.test {
            assertThat(awaitItem()).isEqualTo(TodayUiState.NoUsageAccess)
        }
    }

    @Test
    fun `opens with the default kind from preferences`() = runTest {
        prefs.setDefaultPeriodKind(PeriodKind.MONTH)
        viewModel().uiState.test {
            assertThat(awaitPeriod()).isEqualTo(UsagePeriod.Month(YearMonth.of(2026, 11)))
        }
    }

    @Test
    fun `selecting a kind switches the range and remembers it as the default`() = runTest {
        usage.setSessions(listOf(session(today.minusDays(2), 60), session(today, 30)))
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.onEvent(TodayEvent.SelectKind(PeriodKind.WEEK))
            val week = awaitItem() as TodayUiState.Success
            assertThat(week.period).isEqualTo(UsagePeriod.Week.containing(today))
            assertThat(week.usage.buckets).hasSize(7)
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(prefs.userPreferences.first().defaultPeriodKind).isEqualTo(PeriodKind.WEEK)
    }

    @Test
    fun `switching kind keeps the place of a past period`() = runTest {
        usage.setFirstDay(LocalDate.of(2026, 1, 1))
        val september = PeriodSelection(PeriodKind.MONTH, LocalDate.of(2026, 9, 1)).encode()
        val vm = viewModel(SavedStateHandle(mapOf("period_selection" to september)))
        vm.uiState.test {
            assertThat(awaitPeriod()).isEqualTo(UsagePeriod.Month(YearMonth.of(2026, 9)))
            vm.onEvent(TodayEvent.SelectKind(PeriodKind.DAY))
            assertThat(awaitPeriod()).isEqualTo(UsagePeriod.Day(LocalDate.of(2026, 9, 1)))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `previous navigates back but never before the first recorded day`() = runTest {
        usage.setFirstDay(today.minusDays(1))
        val vm = viewModel()
        vm.uiState.test {
            assertThat((awaitItem() as TodayUiState.Success).canGoBack).isTrue()
            vm.onEvent(TodayEvent.Previous)
            val yesterday = awaitItem() as TodayUiState.Success
            assertThat(yesterday.period).isEqualTo(UsagePeriod.Day(today.minusDays(1)))
            assertThat(yesterday.canGoBack).isFalse()
            assertThat(yesterday.canGoForward).isTrue()
            vm.onEvent(TodayEvent.Previous) // ignored at the bound
            expectNoEvents()
        }
    }

    @Test
    fun `week navigation stops at the current week and Now returns to it`() = runTest {
        prefs.setDefaultPeriodKind(PeriodKind.WEEK)
        usage.setFirstDay(LocalDate.of(2026, 11, 1))
        val vm = viewModel()
        vm.uiState.test {
            val current = awaitItem() as TodayUiState.Success
            assertThat(current.canGoForward).isFalse()
            vm.onEvent(TodayEvent.Next) // never into the future
            expectNoEvents()
            vm.onEvent(TodayEvent.Previous)
            val week48 = awaitItem() as TodayUiState.Success
            assertThat((week48.period as UsagePeriod.Week).weekNumber).isEqualTo(48)
            assertThat(week48.isCurrent).isFalse()
            vm.onEvent(TodayEvent.GoToNow)
            assertThat(awaitPeriod()).isEqualTo(current.period)
        }
    }

    @Test
    fun `picker ignores periods in the future or before tracking started`() = runTest {
        usage.setFirstDay(LocalDate.of(2026, 11, 1))
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.onEvent(TodayEvent.SelectPeriod(UsagePeriod.Month(YearMonth.of(2026, 12))))
            vm.onEvent(TodayEvent.SelectPeriod(UsagePeriod.Month(YearMonth.of(2026, 10))))
            expectNoEvents()
            vm.onEvent(TodayEvent.SelectPeriod(UsagePeriod.Day(LocalDate.of(2026, 11, 5))))
            assertThat(awaitPeriod()).isEqualTo(UsagePeriod.Day(LocalDate.of(2026, 11, 5)))
        }
    }

    @Test
    fun `selection survives process death`() = runTest {
        val handle = SavedStateHandle()
        val first = viewModel(handle)
        first.uiState.test {
            awaitItem()
            first.onEvent(TodayEvent.SelectKind(PeriodKind.LAST_48H))
            awaitItem()
            cancelAndIgnoreRemainingEvents()
        }
        viewModel(handle).uiState.test {
            assertThat(awaitPeriod()).isEqualTo(UsagePeriod.Rolling.Last48Hours)
        }
    }

    @Test
    fun `resume triggers ingestion`() = runTest {
        val vm = viewModel()
        vm.onEvent(TodayEvent.Resumed)
        assertThat(usage.refreshCount).isEqualTo(1)
    }

    @Test
    fun `week start preference changes week boundaries`() = runTest {
        prefs.setDefaultPeriodKind(PeriodKind.WEEK)
        prefs.setWeekStart(WeekStart.LOCALE)
        viewModel().uiState.test {
            val week = awaitPeriod() as UsagePeriod.Week
            assertThat(week.weekFields).isEqualTo(WeekFields.of(Locale.getDefault()))
        }
    }

    private suspend fun ReceiveTurbine<TodayUiState>.awaitPeriod(): UsagePeriod =
        (awaitItem() as TodayUiState.Success).period
}
