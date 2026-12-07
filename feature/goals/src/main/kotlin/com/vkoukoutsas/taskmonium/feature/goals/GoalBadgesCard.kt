package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.AchievementScope
import com.vkoukoutsas.taskmonium.core.model.Milestones
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** ACH-04 (A-ACH-14): one goal's achievements and its next completion milestone. */
data class GoalBadges(
    /** This goal's own achievements (completions and streaks), newest first. */
    val earned: List<Achievement>,
    /** Windows reached (or limits kept) so far, from stored results. */
    val completions: Int,
) {
    val next: Int get() = Milestones.next(completions)
    val left: Int get() = next - completions

    companion object {
        /** Keeps [all]'s achievements of goal [ruleUid], newest first; null when the goal has no results yet. */
        fun of(ruleUid: String, all: List<Achievement>, completions: Int, hasResults: Boolean): GoalBadges? {
            if (!hasResults) return null
            val own = all.filter { it.scope == AchievementScope.RULE && it.ruleUid == ruleUid }
                .sortedWith(compareByDescending<Achievement> { it.earnedDay }.thenByDescending { it.threshold })
            return GoalBadges(own, completions)
        }
    }
}

@Composable
internal fun GoalBadgesCard(badges: GoalBadges, modifier: Modifier = Modifier) {
    val res = LocalResources.current
    val dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(currentLocale())
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(badgesTitle(res, badges), style = MaterialTheme.typography.titleSmall)
            Text(badgesNextText(res, badges), style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(
                progress = { badges.completions.toFloat() / badges.next },
                modifier = Modifier.fillMaxWidth(),
            )
            badges.earned.take(SHOWN).forEach { achievement ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.EmojiEvents, contentDescription = null)
                    Column {
                        Text(achievementTitle(res, achievement), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            dates.format(achievement.earnedDay),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (badges.earned.size > SHOWN) {
                val extra = badges.earned.size - SHOWN
                Text(
                    pluralStringResource(R.plurals.goals_badges_more_on_page, extra, extra),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** "Achievements · 3"; "Achievements". */
internal fun badgesTitle(res: Resources, badges: GoalBadges): String = if (badges.earned.isEmpty()) {
    res.getString(R.string.goals_badges_title)
} else {
    res.getString(R.string.goals_badges_title_count, badges.earned.size)
}

/** "3 more for 10 · 7 so far"; "Reach it once for its first achievement". */
internal fun badgesNextText(res: Resources, badges: GoalBadges): String = when (badges.completions) {
    0 -> res.getString(R.string.goals_badges_reach_once)

    else -> res.getQuantityString(
        R.plurals.goals_ach_more_for,
        badges.left,
        badges.left,
        badges.next,
        badges.completions,
    )
}

private const val SHOWN = 5
