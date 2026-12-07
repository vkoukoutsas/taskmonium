package com.vkoukoutsas.taskmonium.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.ui.formatDuration
import java.text.NumberFormat
import java.util.Locale

/** FIT-18 (A-FIT-18): today's steps and activity next to screen time; opens the Fitness tab. */
@Composable
internal fun FitnessTodayCard(fitness: FitnessToday, onOpenFitness: () -> Unit) {
    Card(
        onClick = onOpenFitness,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp).semantics(mergeDescendants = true) {},
        ) {
            Icon(Icons.AutoMirrored.Outlined.DirectionsWalk, contentDescription = null)
            Text(fitnessTodayText(fitness), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** "4,210 steps · 42m active"; either part alone when the other has nothing. */
internal fun fitnessTodayText(fitness: FitnessToday, locale: Locale = Locale.getDefault()): String = listOfNotNull(
    fitness.steps?.let { "${NumberFormat.getIntegerInstance(locale).format(it)} ${if (it == 1L) "step" else "steps"}" },
    fitness.activeMillis.takeIf { it > 0 }?.let { "${formatDuration(it)} active" },
).joinToString(" · ")
