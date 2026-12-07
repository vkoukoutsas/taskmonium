package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.model.RuleMetric

/** FIT-13: steps or an activity group, and for activities minutes or sessions. Fitness goals are "at least". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FitnessTargetSection(state: RuleEditorUiState.Editing, onEvent: (RuleEditorEvent) -> Unit) {
    val choice = state.fitnessChoice
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.goals_fitness_what), inset = false)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FitnessChoice.entries.forEach { option ->
                FilterChip(
                    selected = choice == option,
                    onClick = { onEvent(RuleEditorEvent.SelectFitness(option)) },
                    label = { Text(stringResource(option.labelRes)) },
                )
            }
        }
        if (choice != null && choice != FitnessChoice.STEPS) {
            SectionHeader(stringResource(R.string.goals_fitness_count), inset = false)
            ChoiceRow(
                listOf(
                    RuleMetric.ACTIVITY_MINUTES to stringResource(R.string.goals_label_minutes),
                    RuleMetric.ACTIVITY_SESSIONS to stringResource(R.string.goals_fitness_sessions),
                ),
                selected = state.form.metric,
                onSelect = { onEvent(RuleEditorEvent.SetActivityMeasure(it)) },
            )
        }
        Text(
            stringResource(
                when (choice) {
                    FitnessChoice.STEPS -> R.string.goals_fitness_desc_steps
                    FitnessChoice.WALKING_HIKING -> R.string.goals_fitness_desc_walking
                    FitnessChoice.CYCLING -> R.string.goals_fitness_desc_cycling
                    FitnessChoice.ANY, null -> R.string.goals_fitness_desc_any
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
