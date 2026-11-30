package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme

/**
 * Milestone M3 (docs/features/goals.md). Planned:
 *   GOAL-01 list rules with today's progress (EvaluateUsageRulesUseCase, already implemented)
 *   GOAL-02 create/edit a rule: target (app / category / total), type (limit / stay-under / reach-at-least),
 *           minutes per day, active days
 *   GOAL-05 badges on Today rows
 *   GOAL-06 limit monitor: notification at 80% and 100% (WorkManager + foreground check)
 *   GOAL-07 optional "time's up" screen when opening an app over its limit (see ADR-0009)
 * TODO(GOAL-01): replace this placeholder with GoalsViewModel + list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoalsScreen(modifier: Modifier = Modifier) {
    Scaffold(modifier = modifier, topBar = { TopAppBar(title = { Text("Goals & limits") }) }) { padding ->
        EmptyState(
            icon = Icons.Outlined.Flag,
            title = "Goals & limits are coming",
            body = "Set a daily limit for an app or category, or a goal like \"15 minutes of Duolingo\", " +
                "and see progress here.",
            modifier = Modifier.padding(padding),
        )
    }
}

@Preview
@Composable
private fun GoalsPreview() {
    TaskmoniumTheme { GoalsScreen() }
}
