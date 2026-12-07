package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.phrase
import java.time.DayOfWeek

/**
 * CMB-07 (C5): "Every time", "On N days" or "In N weeks" of a week, month or year. The count is capped by what the
 * period can have on the goal's days (C4). Hidden for other periods.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RepeatSection(
    period: RulePeriod,
    repeat: RuleRepeat?,
    days: Set<DayOfWeek>,
    onEvent: (RuleEditorEvent) -> Unit,
) {
    val units = RepeatUnit.entries.filter { RuleRepeat.maxCount(it, period, days) != null }
    if (units.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("Counts", inset = false)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = repeat == null,
                onClick = { onEvent(RuleEditorEvent.SetRepeat(null, 0)) },
                label = { Text("Over the whole ${periodNoun(period)}") },
            )
            units.forEach { unit ->
                FilterChip(
                    selected = repeat?.unit == unit,
                    onClick = { onEvent(RuleEditorEvent.SetRepeat(unit, defaultCount(unit, period, days))) },
                    label = { Text(if (unit == RepeatUnit.DAY) "On some days" else "In some weeks") },
                )
            }
        }
        if (repeat != null) {
            val most = RuleRepeat.maxCount(repeat.unit, period, days) ?: 1
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedButton(
                    onClick = { onEvent(RuleEditorEvent.SetRepeat(repeat.unit, repeat.count - 1)) },
                    enabled = repeat.count > 1,
                    modifier = Modifier.semantics { contentDescription = "Fewer" },
                ) { Text("−") }
                Text(repeat.phrase(period), style = MaterialTheme.typography.titleMedium)
                OutlinedButton(
                    onClick = { onEvent(RuleEditorEvent.SetRepeat(repeat.unit, repeat.count + 1)) },
                    enabled = repeat.count < most,
                    modifier = Modifier.semantics { contentDescription = "More" },
                ) { Text("+") }
            }
        }
        Text(
            when (repeat?.unit) {
                null -> "The amount is for the whole ${periodNoun(period)}."
                RepeatUnit.DAY -> "The amount is for each day. Only the goal's days count."
                RepeatUnit.WEEK -> "The amount is for each week. A week counts in the month or year it ends in."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun periodNoun(period: RulePeriod): String = when (period) {
    RulePeriod.Weekly -> "week"
    RulePeriod.Monthly -> "month"
    RulePeriod.Yearly -> "year"
    else -> "period"
}

/** A starting count: 5 days a week (fewer with fewer days), 20 days a month, 3 weeks a month… */
private fun defaultCount(unit: RepeatUnit, period: RulePeriod, days: Set<DayOfWeek>): Int {
    val most = RuleRepeat.maxCount(unit, period, days) ?: 1
    val usual = when (unit) {
        RepeatUnit.DAY -> when (period) {
            RulePeriod.Weekly -> DAYS_A_WEEK
            RulePeriod.Monthly -> DAYS_A_MONTH
            else -> DAYS_A_YEAR
        }

        RepeatUnit.WEEK -> if (period == RulePeriod.Monthly) WEEKS_A_MONTH else WEEKS_A_YEAR
    }
    return usual.coerceAtMost(most)
}

private const val DAYS_A_WEEK = 5
private const val DAYS_A_MONTH = 20
private const val DAYS_A_YEAR = 200
private const val WEEKS_A_MONTH = 3
private const val WEEKS_A_YEAR = 40
