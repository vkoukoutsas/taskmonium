package com.vkoukoutsas.taskmonium

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.message.AppMessage
import com.vkoukoutsas.taskmonium.core.common.message.AppMessageAction
import com.vkoukoutsas.taskmonium.core.common.message.AppMessages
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

    private companion object {
        const val MARKER = 42
    }
}
