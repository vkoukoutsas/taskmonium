package com.vkoukoutsas.taskmonium.feature.goals

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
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
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.ui.RuleProgressRow
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import java.time.LocalDate

@Composable
internal fun GoalsScreen(
    onAddRule: (TrackingDomain) -> Unit,
    onEditRule: (ruleId: Long) -> Unit,
    onGrantAccessClick: () -> Unit,
    onOpenFitness: () -> Unit,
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
        GoalsActions(onAddRule, onEditRule, onGrantAccessClick, onOpenFitness),
        notifications = rememberNotificationPermission(),
    )
}

/** What the Goals tab can open. */
internal data class GoalsActions(
    val onAddRule: (TrackingDomain) -> Unit,
    val onEditRule: (Long) -> Unit,
    val onGrantAccessClick: () -> Unit,
    val onOpenFitness: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoalsContent(
    uiState: GoalsUiState,
    onEvent: (GoalsEvent) -> Unit,
    actions: GoalsActions,
    modifier: Modifier = Modifier,
    notifications: NotificationPermission = NotificationPermission(allowed = true, request = {}),
) {
    val success = uiState as? GoalsUiState.Success
    val reordering = success?.reordering == true
    BackHandler(enabled = reordering) { onEvent(GoalsEvent.SetReordering(false)) }
    Scaffold(
        modifier = modifier,
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(if (reordering) "Order" else "Goals") },
                    actions = {
                        when {
                            reordering -> TextButton(onClick = { onEvent(GoalsEvent.SetReordering(false)) }) {
                                Text("Done")
                            }

                            (success?.items?.size ?: 0) >= 2 -> IconButton(
                                onClick = { onEvent(GoalsEvent.SetReordering(true)) },
                            ) {
                                Icon(Icons.Outlined.SwapVert, contentDescription = "Change order")
                            }
                        }
                    },
                )
                if (success?.showsDomainTabs == true) DomainTabs(success.domain, onEvent)
            }
        },
        floatingActionButton = {
            if (success != null && success.items.isNotEmpty() && !reordering) {
                ExtendedFloatingActionButton(
                    onClick = { actions.onAddRule(success.domain) },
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
                EmptyGoals(uiState.domain, actions, Modifier.padding(padding))
            } else if (uiState.reordering) {
                ReorderList(uiState.items, { onEvent(GoalsEvent.SaveOrder(it)) }, Modifier.padding(padding))
            } else {
                RuleList(uiState, onEvent, actions, notifications, Modifier.padding(padding))
            }
        }
    }
}

/** FIT-13: "Screen time | Fitness", remembered by the view model. */
@Composable
private fun DomainTabs(domain: TrackingDomain, onEvent: (GoalsEvent) -> Unit) {
    PrimaryTabRow(selectedTabIndex = domain.ordinal) {
        TrackingDomain.entries.forEach { option ->
            Tab(
                selected = option == domain,
                onClick = { onEvent(GoalsEvent.SelectDomain(option)) },
                text = { Text(if (option == TrackingDomain.SCREEN_TIME) "Screen time" else "Fitness") },
            )
        }
    }
}

@Composable
private fun EmptyGoals(domain: TrackingDomain, actions: GoalsActions, modifier: Modifier) {
    if (domain == TrackingDomain.FITNESS) {
        EmptyState(
            icon = Icons.AutoMirrored.Outlined.DirectionsWalk,
            title = "No fitness goals yet",
            body = "Set a goal for steps, like “8,000 steps a day”, or for walks, hikes and rides, like " +
                "“3 rides a week”. Weekly and monthly goals let a lazy day be made up later.",
            actionLabel = "Add a fitness goal",
            onAction = { actions.onAddRule(TrackingDomain.FITNESS) },
            modifier = modifier,
        )
    } else {
        EmptyState(
            icon = Icons.Outlined.Flag,
            title = "No goals or limits yet",
            body = "Set a minimum for what you want more of, like “German learning: at least 2 hours”, " +
                "or a limit for what you want less of, like “Entertainment: at most 1 hour”. " +
                "Per app or per category.",
            actionLabel = "Add a goal or limit",
            onAction = { actions.onAddRule(TrackingDomain.SCREEN_TIME) },
            modifier = modifier,
        )
    }
}

@Composable
private fun RuleList(
    state: GoalsUiState.Success,
    onEvent: (GoalsEvent) -> Unit,
    actions: GoalsActions,
    notifications: NotificationPermission,
    modifier: Modifier = Modifier,
) {
    val measured = state.measured
    LazyColumn(modifier.fillMaxSize()) {
        if (state.domain == TrackingDomain.FITNESS) {
            fitnessBanners(state, actions.onOpenFitness)
        } else {
            screenTimeBanners(state, onEvent, actions.onGrantAccessClick)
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
        if (measured) {
            item(key = "summary") { Summary(state) }
            // GOAL-13: the tiles answer "how am I doing?" at a glance; the list below keeps details and editing.
            item(key = "tiles") { GoalTiles(state, actions.onEditRule) }
        }
        section("Limits", state.limits, measured, actions.onEditRule)
        section("Goals", state.goals, measured, actions.onEditRule)
        section("Not active today", state.notToday, measured, actions.onEditRule)
        section("Paused", state.paused, measured, actions.onEditRule)
        item {
            Text(
                if (state.domain == TrackingDomain.FITNESS) {
                    "Steps, walks, hikes and rides from Health Connect. An activity recorded by two apps counts once."
                } else {
                    "Today's usage of apps that aren't hidden. An app's minutes count for its own rules, its " +
                        "category's rules and all screen time."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            )
        }
    }
}

private fun LazyListScope.screenTimeBanners(
    state: GoalsUiState.Success,
    onEvent: (GoalsEvent) -> Unit,
    onGrantAccessClick: () -> Unit,
) {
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
}

/** FIT-13: Health Connect not connected, no background access, a failed sync, the history import. */
private fun LazyListScope.fitnessBanners(state: GoalsUiState.Success, onOpenFitness: () -> Unit) {
    val fitness = state.fitness ?: return
    val permissions = fitness.permissions
    val banner: Triple<ImageVector, String, String>? = when {
        !fitness.connected -> Triple(Icons.Outlined.LinkOff, "Health Connect isn't connected.", "Connect")

        permissions.backgroundAvailable && !permissions.background -> Triple(
            Icons.Outlined.Schedule,
            "No background access: progress updates when you open the app, and there are no fitness reminders.",
            "Fix",
        )

        fitness.lastSyncFailed -> Triple(Icons.Outlined.ErrorOutline, "Couldn't read Health Connect.", "Open")

        fitness.import.running -> Triple(
            Icons.Outlined.Schedule,
            "Importing history from Health Connect. Weekly and monthly progress fills in as it goes.",
            "Open",
        )

        else -> null
    }
    banner?.let { (icon, text, action) ->
        item(key = "fitness-banner") { Banner(icon, text, action, onOpenFitness) }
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
                allItems = listOf(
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
                ),
                today = LocalDate.of(2026, 11, 30),
                domain = TrackingDomain.SCREEN_TIME,
                hasUsageAccess = true,
                lastRefreshedAt = null,
                isStale = false,
            ),
            onEvent = {},
            actions = GoalsActions({}, {}, {}, {}),
        )
    }
}
