package com.vkoukoutsas.taskmonium.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnboardingUiState(val hasUsageAccess: Boolean = false)

sealed interface OnboardingEffect {
    /** Access granted: leave onboarding. */
    data object Done : OnboardingEffect
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val usageRepository: UsageRepository,
    private val userDataRepository: UserDataRepository,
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
    @Suppress("TooGenericExceptionCaught") // a DataStore failure must not block leaving onboarding
    fun onResume() {
        val granted = usageRepository.hasUsageAccess()
        _uiState.value = OnboardingUiState(granted)
        if (!granted || finishing) return
        finishing = true
        viewModelScope.launch {
            try {
                userDataRepository.setOnboardingCompleted()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Not persisted: the next cold start shows onboarding again, which then passes straight through.
            }
            _effects.send(OnboardingEffect.Done)
        }
    }
}
