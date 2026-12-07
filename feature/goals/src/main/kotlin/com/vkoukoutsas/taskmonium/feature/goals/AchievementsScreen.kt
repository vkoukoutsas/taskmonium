package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.domain.EarnAchievementsUseCase.GoalMilestone
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.scopeLabel
import com.vkoukoutsas.taskmonium.core.model.title
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun AchievementsScreen(onBack: () -> Unit, viewModel: AchievementsViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    AchievementsContent(uiState, onBack)
}

/** ACH-04: what was earned, newest first, and what is next ("3 more for 10"). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AchievementsContent(uiState: AchievementsUiState, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Achievements") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        when (uiState) {
            AchievementsUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }

            is AchievementsUiState.Success -> if (uiState.total == 0 && uiState.next.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.EmojiEvents,
                    title = "No achievements yet",
                    body = "Reach a goal, or keep under a limit, and its first achievement is yours. " +
                        "Days on which you reach every goal count as perfect days.",
                    modifier = Modifier.padding(padding),
                )
            } else {
                AchievementList(uiState, Modifier.padding(padding))
            }
        }
    }
}

@Composable
private fun AchievementList(state: AchievementsUiState.Success, modifier: Modifier) {
    val dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    LazyColumn(modifier.fillMaxSize()) {
        item(key = "total") {
            Text(
                text = if (state.total == 1) "1 achievement" else "${state.total} achievements",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
        if (state.next.isNotEmpty()) {
            item(key = "next-title") { SectionTitle("Next up") }
            items(state.next, key = { "next-${it.ruleUid}" }) { NextRow(it) }
        }
        state.sections.forEach { section ->
            item(key = "title-${section.title}") { SectionTitle(section.title) }
            items(section.achievements, key = { it.uid.ifEmpty { it.key } }) { achievement ->
                AchievementRow(achievement, dates)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun NextRow(milestone: GoalMilestone) {
    ListItem(
        content = { Text(milestone.name) },
        supportingContent = {
            Column {
                Text(nextText(milestone))
                LinearProgressIndicator(
                    progress = { milestone.completions.toFloat() / milestone.next },
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
    )
}

@Composable
private fun AchievementRow(achievement: Achievement, dates: DateTimeFormatter) {
    ListItem(
        leadingContent = { Icon(Icons.Outlined.EmojiEvents, contentDescription = null) },
        content = { Text(achievement.title) },
        supportingContent = { Text(earnedText(achievement, dates)) },
    )
}

/** "3 more for 10 · 7 so far". */
internal fun nextText(milestone: GoalMilestone): String {
    val more = if (milestone.left == 1) "1 more" else "${milestone.left} more"
    return "$more for ${milestone.next} · ${milestone.completions} so far"
}

/** "Fitness · 5 Dec 2026 · from your history". */
internal fun earnedText(achievement: Achievement, dates: DateTimeFormatter): String = listOfNotNull(
    achievement.scopeLabel,
    dates.format(achievement.earnedDay),
    "from your history".takeIf { achievement.source == ResultSource.BACKFILL },
).joinToString(" · ")
