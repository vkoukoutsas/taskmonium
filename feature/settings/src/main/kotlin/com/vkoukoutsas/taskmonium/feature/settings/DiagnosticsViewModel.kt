package com.vkoukoutsas.taskmonium.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.diagnostics.DiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.model.DiagnosticsReport
import com.vkoukoutsas.taskmonium.core.model.toShareText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface DiagnosticsUiState {
    data object Loading : DiagnosticsUiState
    data class Ready(val report: DiagnosticsReport) : DiagnosticsUiState
}

/** D-4: Settings → Diagnostics. The report is built on open and after Clear; Share sends it as text. */
@HiltViewModel
class DiagnosticsViewModel @Inject constructor(private val diagnostics: DiagnosticsRepository) : ViewModel() {

    private val _uiState = MutableStateFlow<DiagnosticsUiState>(DiagnosticsUiState.Loading)
    val uiState: StateFlow<DiagnosticsUiState> = _uiState.asStateFlow()

    init {
        reload()
    }

    fun reload() {
        viewModelScope.launch { _uiState.value = DiagnosticsUiState.Ready(diagnostics.report()) }
    }

    fun clear() {
        viewModelScope.launch {
            diagnostics.clear()
            _uiState.value = DiagnosticsUiState.Ready(diagnostics.report())
        }
    }

    /** The text "Share report" sends, or null while loading. */
    fun shareText(): String? = (uiState.value as? DiagnosticsUiState.Ready)?.report?.toShareText()
}
