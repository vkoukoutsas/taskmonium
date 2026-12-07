package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import com.vkoukoutsas.taskmonium.core.model.Streaks

/**
 * GOAL-03 / CUS-11: streak, best streak, how often it was reached, and the last windows as dots (filled: reached,
 * red: missed, outlined: paused, not running or no data). Shown once the goal has stored results.
 */
@Composable
internal fun GoalHistoryCard(history: GoalHistory, modifier: Modifier = Modifier) {
    val res = LocalResources.current
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.goals_history_title), style = MaterialTheme.typography.titleSmall)
            Text(streakText(res, history), style = MaterialTheme.typography.bodyLarge)
            Text(reachedText(res, history), style = MaterialTheme.typography.bodyMedium)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.semantics { contentDescription = stripDescription(res, history.recent) },
            ) {
                history.recent.forEach { Dot(it) }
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
    if (open) MonthCalendarView(history.days)
}

@Composable
private fun Dot(result: RuleResult) {
    val colors = MaterialTheme.colorScheme
    val shape = CircleShape
    val base = Modifier.size(DOT_SIZE.dp)
    val dot = when {
        result.isSuccess -> base.background(colors.primary, shape)
        Streaks.isNeutral(result.status) -> base.border(1.dp, colors.outline, shape)
        else -> base.background(colors.error, shape)
    }
    Box(dot)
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

/** For TalkBack: "Last 14: 10 reached, 3 missed, 1 not counted". */
internal fun stripDescription(res: Resources, recent: List<RuleResult>): String {
    val reached = recent.count { it.isSuccess }
    val neutral = recent.count { Streaks.isNeutral(it.status) }
    val missed = recent.size - reached - neutral
    return res.getString(R.string.goals_history_strip_description, recent.size, reached, missed, neutral)
}

private const val DOT_SIZE = 14
