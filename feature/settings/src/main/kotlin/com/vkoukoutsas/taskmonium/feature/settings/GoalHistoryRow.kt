package com.vkoukoutsas.taskmonium.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.domain.FinalizeRuleResultsUseCase
import com.vkoukoutsas.taskmonium.core.model.ResultsProgress
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * GOAL-19: "Recalculate goal history" works out every past window again with today's goal settings and replaces the
 * stored results. Cancel (or leaving the page) keeps what was finished; the next run carries on from there.
 */
@HiltViewModel
class GoalHistoryViewModel @Inject constructor(private val finalize: FinalizeRuleResultsUseCase) : ViewModel() {
    /** The calculation while it runs (also the one-time history or a daily run that covers many days). */
    val progress: StateFlow<ResultsProgress?> = finalize.progress

    private var job: Job? = null

    fun recalculate() {
        if (job?.isActive == true) return
        job = viewModelScope.launch { finalize.recalculate() }
    }

    fun cancel() {
        job?.cancel()
    }
}

@Composable
internal fun GoalHistoryRow(enabled: Boolean, viewModel: GoalHistoryViewModel = hiltViewModel()) {
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    var confirming by rememberSaveable { mutableStateOf(false) }
    val running = progress
    ListItem(
        content = { Text("Recalculate goal history") },
        supportingContent = {
            Column {
                if (running == null) {
                    Text("Work out every past day, week and month again with your goals as they are set now.")
                } else {
                    Text("Working… ${running.percent} %")
                    LinearProgressIndicator(
                        progress = { running.percent / 100f },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        },
        leadingContent = { Icon(Icons.Outlined.History, contentDescription = null) },
        trailingContent = running?.let { { TextButton(onClick = viewModel::cancel) { Text("Cancel") } } },
        modifier = Modifier.clickable(enabled = enabled && running == null) { confirming = true },
    )
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Recalculate goal history?") },
            text = {
                Text(
                    "Your goals' current settings are applied to the past: a goal you raised last month will count " +
                        "as missed on days it was reached then. Stored results are replaced; screen time, fitness " +
                        "data and your log are not changed.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    viewModel.recalculate()
                }) { Text("Recalculate") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}
