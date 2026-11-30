package com.vkoukoutsas.taskmonium.feature.appdetail

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.data.TestData
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

class AppDetailViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val usage = TestUsageRepository()
    private val apps = TestAppRepository()
    private val pkg = "com.example.chat"

    private fun viewModel() = AppDetailViewModel(
        SavedStateHandle(mapOf("packageName" to pkg, "epochDay" to TestData.today.toEpochDay())),
        usage,
        apps,
    )

    @Test
    fun `shows sessions, totals and a 7-day week`() = runTest {
        apps.setApps(listOf(TestData.app(pkg, "Chat")))
        usage.setSessions(
            listOf(
                UsageSession(pkg, 0, 60_000, TestData.today),
                UsageSession(pkg, 120_000, 300_000, TestData.today),
                UsageSession("other", 0, 999_000, TestData.today),
            ),
        )
        viewModel().uiState.test {
            val state = awaitItem() as AppDetailUiState.Success
            assertThat(state.app.label).isEqualTo("Chat")
            assertThat(state.sessions).hasSize(2)
            assertThat(state.dayTotalMillis).isEqualTo(240_000)
            assertThat(state.longestSessionMillis).isEqualTo(180_000)
            assertThat(state.week).hasSize(7)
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
