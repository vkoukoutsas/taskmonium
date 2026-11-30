package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.domain.RuleTargetInfo
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.ui.RuleProgressRow
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import java.time.LocalDate

@Composable
internal fun GoalsScreen(
    onAddRule: () -> Unit,
    onEditRule: (ruleId: Long) -> Unit,
    onGrantAccessClick: () -> Unit,
    viewModel: GoalsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onEvent(GoalsEvent.Resumed)
        onPauseOrDispose { }
    }
    GoalsContent(
        uiState,
        viewModel::onEvent,
        onAddRule,
        onEditRule,
        onGrantAccessClick,
        notifications = rememberNotificationPermission(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoalsContent(
    uiState: GoalsUiState,
    onEvent: (GoalsEvent) -> Unit,
    onAddRule: () -> Unit,
    onEditRule: (Long) -> Unit,
    onGrantAccessClick: () -> Unit,
    modifier: Modifier = Modifier,
    notifications: NotificationPermission = NotificationPermission(allowed = true, request = {}),
) {
    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text("Goals & limits") }) },
        floatingActionButton = {
            if (uiState is GoalsUiState.Success && uiState.items.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = onAddRule,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Add") },
                )
            }
        },
    ) { padding ->
        when (uiState) {
            GoalsUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }

            is GoalsUiState.Success -> if (uiState.items.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.Flag,
                    title = "No goals or limits yet",
                    body = "Set a minimum for what you want more of, like “German learning: at least 2 hours”, " +
                        "or a limit for what you want less of, like “Entertainment: at most 1 hour”. " +
                        "Per app or per category.",
                    actionLabel = "Add a goal or limit",
                    onAction = onAddRule,
                    modifier = Modifier.padding(padding),
                )
            } else {
                RuleList(uiState, onEvent, onEditRule, onGrantAccessClick, notifications, Modifier.padding(padding))
            }
        }
    }
}

@Composable
private fun RuleList(
    state: GoalsUiState.Success,
    onEvent: (GoalsEvent) -> Unit,
    onEditRule: (Long) -> Unit,
    onGrantAccessClick: () -> Unit,
    notifications: NotificationPermission,
    modifier: Modifier = Modifier,
) {
    val measured = state.hasUsageAccess
    LazyColumn(modifier.fillMaxSize()) {
        when {
            !state.hasUsageAccess -> item {
                Banner(
                    icon = Icons.Outlined.Lock,
                    text = "Usage access is off, so today's progress can't be measured.",
                    action = "Allow",
                    onAction = onGrantAccessClick,
                )
            }

            state.isStale -> item {
                val since = state.lastRefreshedAt?.let { " Showing usage up to ${formatTimeOfDay(it)}." }.orEmpty()
                Banner(
                    icon = Icons.Outlined.Schedule,
                    text = "Not updated recently.$since",
                    action = "Retry",
                    onAction = { onEvent(GoalsEvent.Refresh) },
                )
            }
        }
        if (!notifications.allowed && state.items.any { it.rule.enabled }) {
            item {
                Banner(
                    icon = Icons.Outlined.NotificationsOff,
                    text = "Notifications are off: no limit alerts or goal reminders.",
                    action = "Allow",
                    onAction = notifications.request,
                )
            }
        }
        if (measured) item { Summary(state) }
        section("Limits", state.limits, measured, onEditRule)
        section("Goals", state.goals, measured, onEditRule)
        section("Not active today", state.notToday, measured, onEditRule)
        section("Paused", state.paused, measured, onEditRule)
        item {
            Text(
                "Today's usage of apps that aren't hidden. An app's minutes count for its own rules, its " +
                    "category's rules and all screen time.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            )
        }
    }
}

private fun LazyListScope.section(
    title: String,
    items: List<RuleProgressItem>,
    measured: Boolean,
    onEditRule: (Long) -> Unit,
) {
    if (items.isEmpty()) return
    item(key = "header-$title") {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
                .semantics { heading() },
        )
    }
    items(items, key = { "$title-${it.rule.id}" }) { item ->
        RuleProgressRow(
            progress = item.progress,
            targetName = item.target.name,
            packageName = item.target.packageName,
            categoryColorArgb = item.target.categoryColorArgb,
            isMissing = item.target.isMissing,
            measured = measured,
            onClick = { onEditRule(item.rule.id) },
        )
    }
}

@Composable
private fun Summary(state: GoalsUiState.Success) {
    val parts = listOfNotNull(
        state.limits.takeIf { it.isNotEmpty() }?.let { "${state.limitsRespected} of ${it.size} limits respected" },
        state.goals.takeIf { it.isNotEmpty() }?.let { "${state.goalsReached} of ${it.size} goals reached" },
    )
    if (parts.isEmpty()) return
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Today", style = MaterialTheme.typography.labelLarge)
            parts.forEach { Text(it, style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun Banner(icon: ImageVector, text: String, action: String, onAction: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Icon(icon, contentDescription = null)
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(12.dp))
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@Preview
@Composable
private fun GoalsPreview() {
    fun item(
        id: Long,
        target: RuleTarget,
        type: RuleType,
        minutes: Int,
        used: Int,
        status: RuleStatus,
        info: RuleTargetInfo,
    ) = RuleProgressItem(RuleProgress(UsageRule(id, target, type, minutes), used * 60_000L, status), info)
    TaskmoniumTheme {
        GoalsContent(
            uiState = GoalsUiState.Success(
                items = listOf(
                    item(
                        1,
                        RuleTarget.CategoryTarget(2),
                        RuleType.MIN_GOAL,
                        120,
                        75,
                        RuleStatus.ON_TRACK,
                        RuleTargetInfo("German learning", categoryColorArgb = 0xFF43A047),
                    ),
                    item(
                        2,
                        RuleTarget.CategoryTarget(3),
                        RuleType.LIMIT,
                        60,
                        52,
                        RuleStatus.WARNING,
                        RuleTargetInfo("Entertainment", categoryColorArgb = 0xFFD81B60),
                    ),
                    item(
                        3,
                        RuleTarget.App("com.duolingo"),
                        RuleType.MIN_GOAL,
                        5,
                        12,
                        RuleStatus.REACHED,
                        RuleTargetInfo("Duolingo", packageName = "com.duolingo"),
                    ),
                ),
                today = LocalDate.of(2026, 11, 30),
                hasUsageAccess = true,
                lastRefreshedAt = null,
                isStale = false,
            ),
            onEvent = {},
            onAddRule = {},
            onEditRule = {},
            onGrantAccessClick = {},
        )
    }
}
