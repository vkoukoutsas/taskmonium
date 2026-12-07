package com.vkoukoutsas.taskmonium.feature.settings

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageRetention
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

/** SET-02: the version comes from a fake provider, so no Robolectric is needed. */
class SettingsViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val prefs = TestUserDataRepository()
    private val usage = TestUsageRepository()
    private val apps = TestAppRepository()

    private val fitness = TestFitnessRepository()

    private fun viewModel() = SettingsViewModel(prefs, usage, apps, fitness) { "1.2.3-test" }

    @Test
    fun `emits Success with current preferences, access, last refresh and version`() = runTest {
        usage.setLastRefreshedAt(1_234L)
        viewModel().uiState.test {
            val state = awaitSuccess()
            assertThat(state.preferences).isEqualTo(prefs.userPreferences.value)
            assertThat(state.hasUsageAccess).isTrue()
            assertThat(state.lastRefreshedAt).isEqualTo(1_234L)
            assertThat(state.appVersion).isEqualTo("1.2.3-test")
        }
    }

    @Test
    fun `changing theme persists via repository and is shown`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            awaitSuccess()
            vm.onEvent(SettingsEvent.SetThemeMode(ThemeMode.DARK))
            assertThat(awaitSuccess().preferences.themeMode).isEqualTo(ThemeMode.DARK)
        }
        assertThat(prefs.userPreferences.value.themeMode).isEqualTo(ThemeMode.DARK)
    }

    @Test
    fun `dynamic color and week policy persist`() = runTest {
        val vm = viewModel()
        vm.onEvent(SettingsEvent.SetDynamicColor(false))
        vm.onEvent(SettingsEvent.SetWeekStart(WeekStart.LOCALE))
        assertThat(prefs.userPreferences.value.useDynamicColor).isFalse()
        assertThat(prefs.userPreferences.value.weekStart).isEqualTo(WeekStart.LOCALE)
        vm.onEvent(SettingsEvent.SetUsageRetention(UsageRetention.DAYS_90)) // DATA-02
        assertThat(prefs.userPreferences.value.usageRetention).isEqualTo(UsageRetention.DAYS_90)
    }

    @Test
    fun `access revoked in Android settings shows up on resume`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            assertThat(awaitSuccess().hasUsageAccess).isTrue()
            usage.usageAccess = false
            vm.onEvent(SettingsEvent.Resumed)
            assertThat(awaitSuccess().hasUsageAccess).isFalse()
        }
    }

    @Test
    fun `counts hidden apps for the Hidden apps row`() = runTest {
        apps.setApps(
            listOf(
                TrackedApp("chat", "Chat"),
                TrackedApp("launcher", "Launcher", isExcluded = true, isExcludedByDefault = true),
                TrackedApp("game", "Game", isExcluded = true, hasUserChoice = true),
            ),
        )
        viewModel().uiState.test {
            assertThat(awaitSuccess().hiddenAppCount).isEqualTo(2)
        }
    }

    /** PROD-12 B: deleting fitness data while connected disconnects too, so nothing is read back at once. */
    @Test
    fun `delete fitness data disconnects and resets the import`() = runTest {
        val vm = viewModel()
        vm.onEvent(SettingsEvent.DeleteFitnessData)
        assertThat(fitness.deletes).isEqualTo(1)
        assertThat(fitness.disconnects).isEqualTo(1)
        vm.uiState.test {
            val status = awaitSuccess().fitness!!
            assertThat(status.connected).isFalse()
            assertThat(status.import.done).isFalse()
        }
    }

    @Test
    fun `the delete confirmation says what stays and how data comes back`() {
        assertThat(deleteFitnessMessage(connected = true)).contains("disconnects from Health Connect")
        assertThat(deleteFitnessMessage(connected = false)).doesNotContain("disconnects")
        assertThat(deleteFitnessMessage(connected = false)).contains("Nothing in Health Connect changes")
        assertThat(deleteFitnessMessage(connected = false)).contains("imported again")
    }

    private suspend fun ReceiveTurbine<SettingsUiState>.awaitSuccess(): SettingsUiState.Success {
        while (true) {
            val item = awaitItem()
            if (item is SettingsUiState.Success) return item
        }
    }
}
