package com.vkoukoutsas.taskmonium.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The onboarding pages: usage access, then (first run only, FIT-10) the optional Health Connect page. */
enum class OnboardingStep { USAGE_ACCESS, HEALTH_CONNECT }

data class OnboardingUiState(
    val hasUsageAccess: Boolean = false,
    val step: OnboardingStep = OnboardingStep.USAGE_ACCESS,
)

sealed interface OnboardingEffect {
    /** Usage access granted or skipped (and the Health Connect page answered if shown): leave onboarding. */
    data object Done : OnboardingEffect
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val usageRepository: UsageRepository,
    private val userDataRepository: UserDataRepository,
    private val fitnessRepository: FitnessRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(OnboardingUiState(usageRepository.hasUsageAccess()))
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    private val _effects = Channel<OnboardingEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    /** Done is sent once per ViewModel, however often the screen resumes while leaving. */
    private var finishing = false

    /**
     * Called every time the screen resumes, e.g. when the user comes BACK from the system Usage access screen.
     * There is no callback for special permissions, so re-checking on resume is the standard pattern.
     *
     * TRK-13: leaving does NOT wait for the first ingestion. Today ingests on resume and owns failure display and
     * retry, so a failed or slow first read can't strand the user here.
     */
    fun onResume() {
        val granted = usageRepository.hasUsageAccess()
        _uiState.update { it.copy(hasUsageAccess = granted) }
        if (!granted || finishing) return
        completeUsageAccess()
    }

    /** REV-20: allow skipping Usage Access so users who only want Fitness or Personal Goals can finish onboarding. */
    fun onSkipUsageAccess() {
        if (finishing) return
        completeUsageAccess()
    }

    @Suppress("TooGenericExceptionCaught") // a DataStore failure must not block leaving onboarding
    private fun completeUsageAccess() {
        finishing = true
        viewModelScope.launch {
            val firstRun = try {
                val wasCompleted = userDataRepository.userPreferences.first().hasCompletedOnboarding
                userDataRepository.setOnboardingCompleted()
                !wasCompleted
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Not persisted: the next cold start shows onboarding again, which then passes straight through.
                false
            }
            if (firstRun && offersHealthConnect()) {
                _uiState.update { it.copy(step = OnboardingStep.HEALTH_CONNECT) }
            } else {
                _effects.send(OnboardingEffect.Done)
            }
        }
    }

    /** FIT-10: the Health Connect dialog closed (whatever was granted), or the user chose "Not now". */
    fun onHealthConnectAnswered(connect: Boolean) {
        viewModelScope.launch {
            if (connect) {
                fitnessRepository.refreshConnection()
                fitnessRepository.importIfNeeded()
            }
            _effects.send(OnboardingEffect.Done)
        }
    }

    /** The permissions the Connect button asks for. */
    suspend fun healthPermissionsToRequest(): Set<String> = fitnessRepository.permissionsToRequest()

    /** Only when Health Connect is on the phone, fitness is on and it isn't connected yet. */
    private suspend fun offersHealthConnect(): Boolean {
        fitnessRepository.refreshConnection()
        val status = fitnessRepository.status.first()
        return status.enabled && status.availability == HealthAvailability.AVAILABLE && !status.connected
    }
}
