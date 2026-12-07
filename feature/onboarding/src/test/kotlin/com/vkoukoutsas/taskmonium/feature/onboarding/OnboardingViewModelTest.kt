package com.vkoukoutsas.taskmonium.feature.onboarding

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

class OnboardingViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val usage = TestUsageRepository()
    private val prefs = TestUserDataRepository()
    private val fitness = TestFitnessRepository()

    @Test
    fun `without access nothing happens on resume`() = runTest {
        usage.usageAccess = false
        val vm = OnboardingViewModel(usage, prefs, fitness)
        vm.onResume()
        assertThat(vm.uiState.value.hasUsageAccess).isFalse()
        assertThat(prefs.userPreferences.value.hasCompletedOnboarding).isFalse()
    }

    @Test
    fun `access granted on return completes onboarding and navigates without waiting for ingestion`() = runTest {
        usage.usageAccess = false
        val vm = OnboardingViewModel(usage, prefs, fitness)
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
    fun `first run with Health Connect not connected offers it before leaving`() = runTest {
        fitness.updateStatus { it.copy(permissions = HealthPermissionState.NONE) }
        val vm = OnboardingViewModel(usage, prefs, fitness)
        vm.effects.test {
            vm.onResume()
            expectNoEvents()
            assertThat(vm.uiState.value.step).isEqualTo(OnboardingStep.HEALTH_CONNECT)
            vm.onHealthConnectAnswered(connect = false) // "Not now"
            assertThat(awaitItem()).isEqualTo(OnboardingEffect.Done)
        }
        assertThat(fitness.importRequests).isEqualTo(0)
    }

    @Test
    fun `connecting starts the history import, and a later visit skips the Health Connect page`() = runTest {
        fitness.updateStatus { it.copy(permissions = HealthPermissionState.NONE) }
        val first = OnboardingViewModel(usage, prefs, fitness)
        first.effects.test {
            first.onResume()
            first.onHealthConnectAnswered(connect = true)
            assertThat(awaitItem()).isEqualTo(OnboardingEffect.Done)
        }
        assertThat(fitness.importRequests).isEqualTo(1)

        val again = OnboardingViewModel(usage, prefs, fitness) // e.g. from Today's "Allow usage access"
        again.effects.test {
            again.onResume()
            assertThat(awaitItem()).isEqualTo(OnboardingEffect.Done)
        }
    }

    @Test
    fun `resuming again while leaving never navigates twice`() = runTest {
        val vm = OnboardingViewModel(usage, prefs, fitness)
        vm.effects.test {
            vm.onResume()
            vm.onResume()
            vm.onResume()
            assertThat(awaitItem()).isEqualTo(OnboardingEffect.Done)
            expectNoEvents()
        }
    }

    @Test
    fun `skipping usage access completes onboarding and leaves when Health Connect is not offered`() = runTest {
        usage.usageAccess = false
        val vm = OnboardingViewModel(usage, prefs, fitness)
        vm.effects.test {
            vm.onSkipUsageAccess()
            assertThat(awaitItem()).isEqualTo(OnboardingEffect.Done)
        }
        assertThat(vm.uiState.value.hasUsageAccess).isFalse()
        assertThat(prefs.userPreferences.value.hasCompletedOnboarding).isTrue()
        assertThat(usage.refreshCount).isEqualTo(0)
    }

    @Test
    fun `skipping usage access on first run still offers Health Connect before leaving`() = runTest {
        usage.usageAccess = false
        fitness.updateStatus { it.copy(permissions = HealthPermissionState.NONE) }
        val vm = OnboardingViewModel(usage, prefs, fitness)
        vm.effects.test {
            vm.onSkipUsageAccess()
            expectNoEvents()
            assertThat(vm.uiState.value.step).isEqualTo(OnboardingStep.HEALTH_CONNECT)
            assertThat(prefs.userPreferences.value.hasCompletedOnboarding).isTrue()
            vm.onHealthConnectAnswered(connect = false)
            assertThat(awaitItem()).isEqualTo(OnboardingEffect.Done)
        }
        assertThat(fitness.importRequests).isEqualTo(0)
    }

    @Test
    fun `skipping usage access on a later visit skips Health Connect and leaves`() = runTest {
        usage.usageAccess = false
        prefs.setOnboardingCompleted()
        fitness.updateStatus { it.copy(permissions = HealthPermissionState.NONE) }
        val vm = OnboardingViewModel(usage, prefs, fitness)
        vm.effects.test {
            vm.onSkipUsageAccess()
            assertThat(awaitItem()).isEqualTo(OnboardingEffect.Done)
        }
        assertThat(vm.uiState.value.step).isEqualTo(OnboardingStep.USAGE_ACCESS)
    }

    @Test
    fun `tapping skip twice never navigates twice`() = runTest {
        usage.usageAccess = false
        val vm = OnboardingViewModel(usage, prefs, fitness)
        vm.effects.test {
            vm.onSkipUsageAccess()
            vm.onSkipUsageAccess()
            assertThat(awaitItem()).isEqualTo(OnboardingEffect.Done)
            expectNoEvents()
        }
    }
}
