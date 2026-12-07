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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.ui.phrase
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
    val res = LocalResources.current
    val fewerDesc = stringResource(R.string.goals_repeat_fewer)
    val moreDesc = stringResource(R.string.goals_repeat_more)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.goals_repeat_section), inset = false)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = repeat == null,
                onClick = { onEvent(RuleEditorEvent.SetRepeat(null, 0)) },
                label = { Text(stringResource(wholePeriodRes(period))) },
            )
            units.forEach { unit ->
                FilterChip(
                    selected = repeat?.unit == unit,
                    onClick = { onEvent(RuleEditorEvent.SetRepeat(unit, defaultCount(unit, period, days))) },
                    label = {
                        Text(
                            stringResource(
                                if (unit == RepeatUnit.DAY) {
                                    R.string.goals_repeat_some_days
                                } else {
                                    R.string.goals_repeat_some_weeks
                                },
                            ),
                        )
                    },
                )
            }
        }
        if (repeat != null) {
            val most = RuleRepeat.maxCount(repeat.unit, period, days) ?: 1
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedButton(
                    onClick = { onEvent(RuleEditorEvent.SetRepeat(repeat.unit, repeat.count - 1)) },
                    enabled = repeat.count > 1,
                    modifier = Modifier.semantics { contentDescription = fewerDesc },
                ) { Text("−") }
                Text(repeat.phrase(res, period), style = MaterialTheme.typography.titleMedium)
                OutlinedButton(
                    onClick = { onEvent(RuleEditorEvent.SetRepeat(repeat.unit, repeat.count + 1)) },
                    enabled = repeat.count < most,
                    modifier = Modifier.semantics { contentDescription = moreDesc },
                ) { Text("+") }
            }
        }
        Text(
            stringResource(
                when (repeat?.unit) {
                    null -> wholePeriodHintRes(period)
                    RepeatUnit.DAY -> R.string.goals_repeat_hint_days
                    RepeatUnit.WEEK -> R.string.goals_repeat_hint_weeks
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun wholePeriodRes(period: RulePeriod): Int = when (period) {
    RulePeriod.Weekly -> R.string.goals_repeat_whole_week
    RulePeriod.Monthly -> R.string.goals_repeat_whole_month
    else -> R.string.goals_repeat_whole_year
}

private fun wholePeriodHintRes(period: RulePeriod): Int = when (period) {
    RulePeriod.Weekly -> R.string.goals_repeat_hint_week
    RulePeriod.Monthly -> R.string.goals_repeat_hint_month
    else -> R.string.goals_repeat_hint_year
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
