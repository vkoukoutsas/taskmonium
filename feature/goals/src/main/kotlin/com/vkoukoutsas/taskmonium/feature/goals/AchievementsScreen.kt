package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.domain.EarnAchievementsUseCase.GoalMilestone
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun AchievementsScreen(
    onBack: () -> Unit,
    onOpenGoal: (UsageRule) -> Unit = {},
    viewModel: AchievementsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    AchievementsContent(uiState, onBack, onOpenGoal)
}

/** ACH-04: what was earned, newest first, and what is next ("3 more for 10"). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AchievementsContent(
    uiState: AchievementsUiState,
    onBack: () -> Unit,
    onOpenGoal: (UsageRule) -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.goals_ach_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.goals_back),
                        )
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
                    title = stringResource(R.string.goals_ach_empty_title),
                    body = stringResource(R.string.goals_ach_empty_body),
                    modifier = Modifier.padding(padding),
                )
            } else {
                AchievementList(uiState, onOpenGoal, Modifier.padding(padding))
            }
        }
    }
}

@Composable
private fun AchievementList(state: AchievementsUiState.Success, onOpenGoal: (UsageRule) -> Unit, modifier: Modifier) {
    val res = LocalResources.current
    val dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(currentLocale())
    LazyColumn(modifier.fillMaxSize()) {
        item(key = "total") {
            Text(
                text = pluralStringResource(R.plurals.goals_ach_total, state.total, state.total),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
        if (state.next.isNotEmpty()) {
            item(key = "next-title") { SectionTitle(stringResource(R.string.goals_ach_next_up)) }
            items(state.next, key = { "next-${it.ruleUid}" }) {
                NextRow(res, it, opens = state.goals[it.ruleUid]?.let { rule -> { onOpenGoal(rule) } })
            }
        }
        state.sections.forEach { section ->
            item(key = "title-${section.titleRes}") { SectionTitle(stringResource(section.titleRes)) }
            items(section.achievements, key = { it.uid.ifEmpty { it.key } }) { achievement ->
                val rule = achievement.ruleUid?.let(state.goals::get)
                AchievementRow(res, achievement, dates, opens = rule?.let { { onOpenGoal(it) } })
            }
        }
    }
}

/** REV-25: a row of a goal that still exists opens it. */
private fun Modifier.opening(opens: (() -> Unit)?): Modifier = if (opens == null) this else clickable(onClick = opens)

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun NextRow(res: Resources, milestone: GoalMilestone, opens: (() -> Unit)?) {
    ListItem(
        modifier = Modifier.opening(opens),
        content = { Text(milestone.name) },
        supportingContent = {
            Column {
                Text(nextText(res, milestone))
                LinearProgressIndicator(
                    progress = { milestone.completions.toFloat() / milestone.next },
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
    )
}

@Composable
private fun AchievementRow(res: Resources, achievement: Achievement, dates: DateTimeFormatter, opens: (() -> Unit)?) {
    ListItem(
        modifier = Modifier.opening(opens),
        leadingContent = { Icon(Icons.Outlined.EmojiEvents, contentDescription = null) },
        content = { Text(achievementTitle(res, achievement)) },
        supportingContent = { Text(earnedText(res, achievement, dates)) },
    )
}

/** "3 more for 10 · 7 so far". */
internal fun nextText(res: Resources, milestone: GoalMilestone): String = res.getQuantityString(
    R.plurals.goals_ach_more_for,
    milestone.left,
    milestone.left,
    milestone.next,
    milestone.completions,
)

/** "Fitness · 5 Dec 2026 · from your history". */
internal fun earnedText(res: Resources, achievement: Achievement, dates: DateTimeFormatter): String = listOfNotNull(
    achievementScopeLabel(res, achievement),
    dates.format(achievement.earnedDay),
    res.getString(R.string.goals_ach_from_history).takeIf { achievement.source == ResultSource.BACKFILL },
).joinToString(" · ")
