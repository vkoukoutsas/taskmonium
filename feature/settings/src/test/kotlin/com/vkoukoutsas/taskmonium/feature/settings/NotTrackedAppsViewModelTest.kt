package com.vkoukoutsas.taskmonium.feature.settings

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.TrackingMode
import com.vkoukoutsas.taskmonium.core.model.TrackingPolicy
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** DNT-06: the list of not-tracked apps and its two actions. */
class NotTrackedAppsViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val policies = TestTrackingPolicyRepository()

    private suspend fun NotTrackedAppsViewModel.apps(check: (List<TrackingPolicy>) -> Boolean = { true }) =
        uiState.first { it is NotTrackedAppsUiState.Success && check(it.apps) }
            .let { (it as NotTrackedAppsUiState.Success).apps }

    @Test
    fun `lists apps not tracked by name, tracking again takes one off the list`() = runTest {
        policies.keepDailyTotals("com.example.zebra")
        policies.eraseAndExclude("com.example.alpha")
        policies.keepDailyTotals("com.example.back")
        policies.trackAgain("com.example.back")
        val vm = NotTrackedAppsViewModel(policies)

        assertThat(vm.apps().map { it.packageName }).containsExactly("com.example.alpha", "com.example.zebra").inOrder()

        vm.onEvent(NotTrackedAppsEvent.EraseAndExclude(vm.apps().last()))
        assertThat(vm.apps { list -> list.all { it.mode == TrackingMode.EXCLUDE } }).hasSize(2)
        assertThat(vm.messages.first()).isEqualTo("com.example.zebra's daily totals were deleted")

        vm.onEvent(NotTrackedAppsEvent.TrackAgain(vm.apps().first()))
        assertThat(vm.apps { it.size == 1 }.single().packageName).isEqualTo("com.example.zebra")
        assertThat(vm.messages.first()).isEqualTo("com.example.alpha is tracked again from now on")
    }

    @Test
    fun `a failed change says nothing was changed`() = runTest {
        policies.keepDailyTotals("com.example.chat")
        policies.failure = IllegalStateException("busy")
        val vm = NotTrackedAppsViewModel(policies)
        vm.onEvent(NotTrackedAppsEvent.EraseAndExclude(vm.apps().single()))
        assertThat(vm.messages.first()).isEqualTo("Couldn't change com.example.chat. Nothing was changed.")
        assertThat(vm.apps().single().mode).isEqualTo(TrackingMode.DAILY_TOTALS)
    }

    @Test
    fun `row text names the mode, the day and a missing app`() {
        val day = LocalDate.of(2026, 12, 7).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        val installed = TrackingPolicy("com.example.chat", TrackingMode.DAILY_TOTALS, day, label = "Chat")
        assertThat(policyText(installed, ZoneOffset.UTC)).startsWith("Daily totals kept · since ")
        assertThat(policyText(installed, ZoneOffset.UTC)).doesNotContain("not installed")
        val gone = installed.copy(mode = TrackingMode.EXCLUDE, label = null)
        assertThat(policyText(gone, ZoneOffset.UTC)).endsWith("· not installed")
        assertThat(gone.displayName).isEqualTo("com.example.chat")
    }
}
