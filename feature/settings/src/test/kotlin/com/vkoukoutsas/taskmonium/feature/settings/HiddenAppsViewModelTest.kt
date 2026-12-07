package com.vkoukoutsas.taskmonium.feature.settings

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

/** SET-04: hidden apps can always be found and shown again, and every change can be undone. */
class HiddenAppsViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val apps = TestAppRepository()
    private val chat = TrackedApp("chat", "Chat")
    private val game = TrackedApp("game", "Game", isExcluded = true, hasUserChoice = true)

    /** A system component without a launcher icon, hidden by default (the Pixel's Key Chain is a real example). */
    private val keyChain =
        TrackedApp("com.android.keychain", "Key Chain", isExcluded = true, isExcludedByDefault = true)

    private fun viewModel() = HiddenAppsViewModel(apps)

    private suspend fun HiddenAppsViewModel.success() =
        uiState.first { it is HiddenAppsUiState.Success } as HiddenAppsUiState.Success

    @Test
    fun `groups apps hidden by the user, hidden by default and shown by the user`() = runTest {
        val shownLauncher = TrackedApp("launcher", "Launcher", isExcludedByDefault = true, hasUserChoice = true)
        apps.setApps(listOf(chat, game, keyChain, shownLauncher))

        val state = viewModel().success()

        assertThat(state.hiddenByYou).containsExactly(game)
        assertThat(state.hiddenByDefault).containsExactly(keyChain)
        assertThat(state.shownByYou).containsExactly(shownLauncher)
    }

    @Test
    fun `showing a user-hidden app clears the choice so it follows its default`() = runTest {
        apps.setApps(listOf(game))
        val vm = viewModel()

        vm.onEvent(HiddenAppsEvent.Show(game))

        val shown = apps.observeApp("game").first()!!
        assertThat(shown.isExcluded).isFalse()
        assertThat(shown.hasUserChoice).isFalse()
        assertThat(vm.success().isEmpty).isTrue()
    }

    @Test
    fun `showing a default-hidden component overrides the default and can be hidden again`() = runTest {
        apps.setApps(listOf(keyChain))
        val vm = viewModel()

        vm.onEvent(HiddenAppsEvent.Show(keyChain))
        val shown = vm.success().shownByYou.single()
        assertThat(shown.isExcluded).isFalse()

        vm.onEvent(HiddenAppsEvent.ResetToDefault(shown))
        assertThat(vm.success().hiddenByDefault.single().packageName).isEqualTo(keyChain.packageName)
    }

    @Test
    fun `every change offers an undo that restores the previous choice`() = runTest {
        apps.setApps(listOf(game))
        val vm = viewModel()
        vm.messages.test {
            vm.onEvent(HiddenAppsEvent.Show(game))
            val message = awaitItem()
            assertThat(message.appLabel).isEqualTo("Game")
            assertThat(message.change).isEqualTo(HiddenAppsMessage.Change.COUNTS_AGAIN)
            assertThat(message.undo).isEqualTo(HiddenAppsEvent.Undo("game", previousChoice = true))

            vm.onEvent(message.undo)
        }
        val restored = apps.observeApp("game").first()!!
        assertThat(restored.isExcluded).isTrue()
        assertThat(restored.hasUserChoice).isTrue()
    }
}
