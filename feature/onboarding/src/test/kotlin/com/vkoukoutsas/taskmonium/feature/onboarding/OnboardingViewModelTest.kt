package com.vkoukoutsas.taskmonium.feature.onboarding

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

class OnboardingViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val usage = TestUsageRepository()
    private val prefs = TestUserDataRepository()

    @Test
    fun `without access nothing happens on resume`() = runTest {
        usage.usageAccess = false
        val vm = OnboardingViewModel(usage, prefs)
        vm.onResume()
        assertThat(vm.uiState.value.hasUsageAccess).isFalse()
        assertThat(prefs.userPreferences.value.hasCompletedOnboarding).isFalse()
    }

    @Test
    fun `access granted on return completes onboarding and navigates without waiting for ingestion`() = runTest {
        usage.usageAccess = false
        val vm = OnboardingViewModel(usage, prefs)
        usage.usageAccess = true // user flipped the toggle in Settings
        vm.effects.test {
            vm.onResume()
            assertThat(awaitItem()).isEqualTo(OnboardingEffect.Done)
        }
        assertThat(prefs.userPreferences.value.hasCompletedOnboarding).isTrue()
        // TRK-13: Today ingests on resume and shows failures with Retry; a failed first read can't block onboarding.
        assertThat(usage.refreshCount).isEqualTo(0)
    }

    @Test
    fun `resuming again while leaving never navigates twice`() = runTest {
        val vm = OnboardingViewModel(usage, prefs)
        vm.effects.test {
            vm.onResume()
            vm.onResume()
            vm.onResume()
            assertThat(awaitItem()).isEqualTo(OnboardingEffect.Done)
            expectNoEvents()
        }
    }
}
