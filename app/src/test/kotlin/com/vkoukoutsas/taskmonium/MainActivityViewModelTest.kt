package com.vkoukoutsas.taskmonium

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.message.AppMessage
import com.vkoukoutsas.taskmonium.core.common.message.AppMessageAction
import com.vkoukoutsas.taskmonium.core.common.message.AppMessages
import com.vkoukoutsas.taskmonium.core.model.UserPreferences
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

/** UI-03: the app-wide message when usage access is turned off. */
class MainActivityViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val usage = TestUsageRepository()
    private val messages = AppMessages()
    private val viewModel = MainActivityViewModel(TestUserDataRepository(), usage, messages)

    @Test
    fun `losing usage access tells once, never having it tells nothing`() = runTest {
        usage.usageAccess = false
        viewModel.onResume() // onboarding: never had it
        usage.usageAccess = true
        viewModel.onResume()
        usage.usageAccess = false
        viewModel.onResume()
        viewModel.onResume() // still off: no second message
        messages.post(AppMessage(MARKER))

        val shown = viewModel.messages.take(2).toList()
        assertThat(shown.first().action).isEqualTo(AppMessageAction.OPEN_USAGE_ACCESS)
        assertThat(shown.last().text).isEqualTo(MARKER)
    }

    @Test
    fun `a message posted while no one listens waits`() = runTest {
        messages.post(AppMessage(MARKER))
        assertThat(viewModel.messages.first().text).isEqualTo(MARKER)
    }

    @Test
    fun `cold start before onboarding shows onboarding even when usage access is granted`() = runTest {
        val userData = TestUserDataRepository(UserPreferences(hasCompletedOnboarding = false))
        usage.usageAccess = true
        val vm = MainActivityViewModel(userData, usage, messages)

        vm.uiState.test {
            assertThat(awaitReady().showOnboarding).isTrue()
        }
    }

    @Test
    fun `cold start after onboarding with usage access off does not reopen onboarding`() = runTest {
        val userData = TestUserDataRepository(UserPreferences(hasCompletedOnboarding = true))
        usage.usageAccess = false
        val vm = MainActivityViewModel(userData, usage, messages)

        vm.uiState.test {
            assertThat(awaitReady().showOnboarding).isFalse()
        }
    }

    @Test
    fun `completing onboarding transitions showOnboarding to false even without usage access`() = runTest {
        val userData = TestUserDataRepository(UserPreferences(hasCompletedOnboarding = false))
        usage.usageAccess = false
        val vm = MainActivityViewModel(userData, usage, messages)

        vm.uiState.test {
            assertThat(awaitReady().showOnboarding).isTrue()
            userData.setOnboardingCompleted()
            assertThat(awaitReady().showOnboarding).isFalse()
        }
    }

    private suspend fun ReceiveTurbine<MainActivityUiState>.awaitReady(): MainActivityUiState.Ready {
        while (true) {
            val item = awaitItem()
            if (item is MainActivityUiState.Ready) return item
        }
    }

    private companion object {
        const val MARKER = 42
    }
}
