package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.model.RuleMetric

/** FIT-13: steps or an activity group, and for activities minutes or sessions. Fitness goals are "at least". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FitnessTargetSection(state: RuleEditorUiState.Editing, onEvent: (RuleEditorEvent) -> Unit) {
    val choice = state.fitnessChoice
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("What", inset = false)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FitnessChoice.entries.forEach { option ->
                FilterChip(
                    selected = choice == option,
                    onClick = { onEvent(RuleEditorEvent.SelectFitness(option)) },
                    label = { Text(option.label) },
                )
            }
        }
        if (choice != null && choice != FitnessChoice.STEPS) {
            SectionHeader("Count", inset = false)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(RuleMetric.ACTIVITY_MINUTES to "Minutes", RuleMetric.ACTIVITY_SESSIONS to "Sessions")
                    .forEach { (metric, label) ->
                        FilterChip(
                            selected = state.form.metric == metric,
                            onClick = { onEvent(RuleEditorEvent.SetActivityMeasure(metric)) },
                            label = { Text(label) },
                        )
                    }
            }
        }
        Text(
            when (choice) {
                FitnessChoice.STEPS -> "Steps from Health Connect, counted once even when phone and watch both count."
                FitnessChoice.WALKING_HIKING -> "Walks and hikes recorded in Health Connect."
                FitnessChoice.CYCLING -> "Bike, e-bike and static bike rides recorded in Health Connect."
                FitnessChoice.ANY, null -> "Every walk, hike and ride. One activity recorded by two apps counts once."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
