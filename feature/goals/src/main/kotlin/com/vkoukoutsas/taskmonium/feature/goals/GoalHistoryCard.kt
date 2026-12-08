package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import com.vkoukoutsas.taskmonium.core.model.Streaks

/**
 * GOAL-03 / CUS-11: streak, best streak, how often it was reached, and the last windows as dots (filled: reached,
 * red: missed, outlined: paused, not running or no data). Shown once the goal has stored results. GOAL-20: windows that
 * ended but are not final yet are named as provisional below the strip; they are never drawn as a result.
 */
@Composable
internal fun GoalHistoryCard(history: GoalHistory, modifier: Modifier = Modifier) {
    val res = LocalResources.current
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.goals_history_title), style = MaterialTheme.typography.titleSmall)
            Text(streakText(res, history), style = MaterialTheme.typography.bodyLarge)
            Text(reachedText(res, history), style = MaterialTheme.typography.bodyMedium)
            // REV-23: wraps at large font scales instead of clipping; the marks differ by shape, not only by color.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.semantics { contentDescription = stripDescription(res, history.recent) },
            ) {
                history.recent.forEach { DotMark(it.kind()) }
            }
            HistoryLegend()
            provisionalText(res, history)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (history.days.isNotEmpty()) MonthToggle(history)
        }
    }
}

/** CUS-11: the month calendar of a daily goal, folded by default. */
@Composable
private fun MonthToggle(history: GoalHistory) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) {
        Text(stringResource(if (open) R.string.goals_history_hide_month else R.string.goals_history_show_month))
    }
    if (open) MonthCalendarView(history.days, weekFields = history.weekFields)
}

/** REV-23: what a mark in the strip or the month calendar means, without relying on color alone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HistoryLegend(modifier: Modifier = Modifier, sampleDays: Boolean = false) {
    FlowRow(
        modifier.clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LegendItem(MarkKind.REACHED, R.string.goals_history_legend_reached, sampleDays)
        LegendItem(MarkKind.MISSED, R.string.goals_history_legend_missed, sampleDays)
        LegendItem(MarkKind.NEUTRAL, R.string.goals_history_legend_neutral, sampleDays)
    }
}

@Composable
private fun LegendItem(kind: MarkKind, label: Int, sampleDay: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (sampleDay) SampleDay(kind) else DotMark(kind)
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
    }
}

internal enum class MarkKind { REACHED, MISSED, NEUTRAL }

private fun RuleResult.kind(): MarkKind = when {
    isSuccess -> MarkKind.REACHED
    Streaks.isNeutral(status) -> MarkKind.NEUTRAL
    else -> MarkKind.MISSED
}

/** Reached: filled with a check. Missed: red with a cross. Paused, not running or no data: an empty outline. */
@Composable
private fun DotMark(kind: MarkKind) {
    val colors = MaterialTheme.colorScheme
    val base = Modifier.size(DOT_SIZE.dp)
    when (kind) {
        MarkKind.REACHED -> Box(base.background(colors.primary, CircleShape), Alignment.Center) {
            Icon(Icons.Filled.Check, null, Modifier.size(MARK_SIZE.dp), tint = colors.onPrimary)
        }

        MarkKind.MISSED -> Box(base.background(colors.error, CircleShape), Alignment.Center) {
            Icon(Icons.Filled.Close, null, Modifier.size(MARK_SIZE.dp), tint = colors.onError)
        }

        MarkKind.NEUTRAL -> Box(base.border(1.dp, colors.outline, CircleShape))
    }
}

/** "4 in a row · best 12"; "No streak yet". */
internal fun streakText(res: Resources, history: GoalHistory): String = when {
    history.best == 0 -> res.getString(R.string.goals_history_no_streak)
    history.current == history.best -> res.getString(R.string.goals_history_streak_best, history.current)
    else -> res.getString(R.string.goals_history_streak_with_best, history.current, history.best)
}

/** "Reached 20 of 25 times"; paused and unmeasured ones are not counted. */
internal fun reachedText(res: Resources, history: GoalHistory): String = when (history.counted) {
    0 -> res.getString(R.string.goals_history_nothing_counted)

    else -> res.getQuantityString(
        R.plurals.goals_history_reached,
        history.counted,
        history.reached,
        history.counted,
    )
}

/** GOAL-20: "1 period that ended is provisional…", or null when every ended window is stored. */
internal fun provisionalText(res: Resources, history: GoalHistory): String? = history.provisional
    .takeIf { it > 0 }
    ?.let { res.getQuantityString(R.plurals.goals_history_provisional, it, it) }

/** For TalkBack: "Last 14: 10 reached, 3 missed, 1 not counted". */
internal fun stripDescription(res: Resources, recent: List<RuleResult>): String {
    val reached = recent.count { it.isSuccess }
    val neutral = recent.count { Streaks.isNeutral(it.status) }
    val missed = recent.size - reached - neutral
    return res.getString(R.string.goals_history_strip_description, recent.size, reached, missed, neutral)
}

private const val DOT_SIZE = 16
private const val MARK_SIZE = 12
