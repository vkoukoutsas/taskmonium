package com.vkoukoutsas.taskmonium.feature.today

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.data.TestData
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.ZoneId

class TodayViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val usage = TestUsageRepository()
    private val time = object : TimeSource {
        override fun nowMillis() = TestData.today.atTime(15, 0).atZone(zone()).toInstant().toEpochMilli()
        override fun zone(): ZoneId = ZoneId.of("UTC")
    }

    private fun viewModel() = TodayViewModel(SavedStateHandle(), usage, time)

    @Test
    fun `shows today's usage`() = runTest {
        usage.setDailyUsage(TestData.dailyUsage(TestData.today, TestData.appUsage("com.chat", minutes = 30)))
        viewModel().uiState.test {
            val state = awaitItem() as TodayUiState.Success
            assertThat(state.isToday).isTrue()
            assertThat(state.usage.totalForegroundMillis).isEqualTo(30 * 60_000L)
            assertThat(state.week).hasSize(7)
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
    fun `previous day navigates back but never before the first recorded day`() = runTest {
        usage.setFirstDay(TestData.today.minusDays(1))
        val vm = viewModel()
        vm.uiState.test {
            assertThat((awaitItem() as TodayUiState.Success).canGoBack).isTrue()
            vm.onEvent(TodayEvent.PreviousDay)
            val yesterday = awaitItem() as TodayUiState.Success
            assertThat(yesterday.date).isEqualTo(TestData.today.minusDays(1))
            assertThat(yesterday.canGoBack).isFalse()
            assertThat(yesterday.canGoForward).isTrue()
        }
    }

    @Test
    fun `resume triggers ingestion`() = runTest {
        val vm = viewModel()
        vm.onEvent(TodayEvent.Resumed)
        assertThat(usage.refreshCount).isEqualTo(1)
    }
}
