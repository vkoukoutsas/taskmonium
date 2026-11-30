package com.vkoukoutsas.taskmonium.feature.appdetail

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.domain.GetPeriodUsageUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.data.TestData
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AppDetailViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val today = TestData.today
    private val zone = ZoneId.of("UTC")
    private val usage = TestUsageRepository()
    private val apps = TestAppRepository()
    private val prefs = TestUserDataRepository()
    private val pkg = "com.example.chat"
    private val time = object : TimeSource {
        override fun nowMillis() = today.atTime(15, 0).atZone(zone()).toInstant().toEpochMilli()
        override fun zone(): ZoneId = this@AppDetailViewModelTest.zone
    }

    private fun viewModel(selection: PeriodSelection = PeriodSelection(PeriodKind.DAY, today)) = AppDetailViewModel(
        SavedStateHandle(mapOf("packageName" to pkg, "period" to selection.encode())),
        usage,
        apps,
        prefs,
        GetPeriodUsageUseCase(usage, time),
        time,
    )

    private fun at(day: LocalDate, hour: Int, minute: Int = 0) =
        day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `shows sessions and totals for the day it was opened on`() = runTest {
        apps.setApps(listOf(TestData.app(pkg, "Chat")))
        usage.setSessions(
            listOf(
                UsageSession(pkg, at(today, 9), at(today, 9, 1), today),
                UsageSession(pkg, at(today, 10), at(today, 10, 3), today),
                UsageSession("other", at(today, 11), at(today, 12), today),
            ),
        )
        viewModel().uiState.test {
            val state = awaitItem() as AppDetailUiState.Success
            assertThat(state.app.label).isEqualTo("Chat")
            assertThat(state.period).isEqualTo(UsagePeriod.Day(today))
            assertThat(state.showsSessions).isTrue()
            assertThat(state.sessions).hasSize(2)
            assertThat(state.totalMillis).isEqualTo(4 * 60_000L)
            assertThat(state.longestSessionMillis).isEqualTo(3 * 60_000L)
            assertThat(state.usage.buckets).hasSize(24)
        }
    }

    @Test
    fun `opens on the range passed by the usage screen`() = runTest {
        val week48 = UsagePeriod.Week.containing(LocalDate.of(2026, 11, 24))
        viewModel(PeriodSelection(PeriodKind.WEEK, week48.firstDay)).uiState.test {
            val state = awaitItem() as AppDetailUiState.Success
            assertThat(state.period).isEqualTo(week48)
            assertThat(state.showsSessions).isFalse()
            assertThat(state.usage.buckets).hasSize(7)
        }
    }

    @Test
    fun `selector switches this app's range`() = runTest {
        usage.setFirstDay(LocalDate.of(2026, 1, 1))
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.onEvent(AppDetailEvent.SelectKind(PeriodKind.YEAR))
            val year = awaitItem() as AppDetailUiState.Success
            assertThat(year.period).isEqualTo(UsagePeriod.Year(2026))
            assertThat(year.usage.buckets).hasSize(12)
            assertThat(year.canGoBack).isFalse()
            assertThat(year.canGoForward).isFalse()
        }
    }

    @Test
    fun `unknown app falls back to package name`() = runTest {
        viewModel().uiState.test {
            assertThat((awaitItem() as AppDetailUiState.Success).app.label).isEqualTo(pkg)
        }
    }

    @Test
    fun `hiding the app updates the repository`() = runTest {
        apps.setApps(listOf(TestData.app(pkg, "Chat")))
        val vm = viewModel()
        vm.uiState.test {
            assertThat((awaitItem() as AppDetailUiState.Success).app.isExcluded).isFalse()
            vm.onEvent(AppDetailEvent.SetHidden(true))
            assertThat((awaitItem() as AppDetailUiState.Success).app.isExcluded).isTrue()
        }
    }
}
