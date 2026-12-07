@file:Suppress("TooManyFunctions") // one composable per part of the Goals tab

package com.vkoukoutsas.taskmonium.feature.goals

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Archive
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.domain.RuleTargetInfo
import com.vkoukoutsas.taskmonium.core.model.GoalEntry
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.ResultsProgress
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.customName
import com.vkoukoutsas.taskmonium.core.ui.EditorMessageEffect
import com.vkoukoutsas.taskmonium.core.ui.RuleProgressRow
import com.vkoukoutsas.taskmonium.core.ui.RuleTargetIcon
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import com.vkoukoutsas.taskmonium.core.ui.ruleAmountText
import java.time.LocalDate

@Composable
internal fun GoalsScreen(
    onAddRule: (TrackingDomain) -> Unit,
    onEditRule: (ruleId: Long) -> Unit,
    onGrantAccessClick: () -> Unit,
    onOpenFitness: () -> Unit,
    onUseTemplate: (GoalTemplate) -> Unit = {},
    onEditCombined: (Long) -> Unit = {},
    onOpenAchievements: () -> Unit = {},
    onOpenGroups: () -> Unit = {},
    /** C9: opened from a combined goal's notification: start on the Combined tab. */
    openCombined: Boolean = false,
    editorMessages: SavedStateHandle? = null,
    viewModel: GoalsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val logEntries by viewModel.logEntries.collectAsStateWithLifecycle()
    val logHistory by viewModel.logHistory.collectAsStateWithLifecycle()
    val notificationsAskedBefore by viewModel.notificationPermissionAsked.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    EditorMessageEffect(editorMessages, snackbar)
    LaunchedEffect(openCombined) { if (openCombined) viewModel.onEvent(GoalsEvent.SelectTab(GoalsTab.COMBINED)) }
    LifecycleResumeEffect(Unit) {
        viewModel.onEvent(GoalsEvent.Resumed)
        onPauseOrDispose { viewModel.onEvent(GoalsEvent.Left) }
    }
    // CUS-06 / UX-31: "Done: Vitamin D · Undo" after a quick log, "Restored …" and "Added … again" likewise.
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbar.currentSnackbarData?.dismiss()
            // ACH-04: a celebration offers "See" (the Achievements page) instead of Undo.
            val action = if (message is GoalsMessage.Earned) "See" else "Undo"
            val duration = if (message is GoalsMessage.Earned) SnackbarDuration.Long else SnackbarDuration.Short
            val result = snackbar.showSnackbar(message.text, action, duration = duration)
            if (result == SnackbarResult.ActionPerformed) {
                message.undo?.let(viewModel::onEvent) ?: onOpenAchievements()
            }
        }
    }
    GoalsContent(
        uiState,
        viewModel::onEvent,
        GoalsActions(
            onAddRule,
            onEditRule,
            onGrantAccessClick,
            onOpenFitness,
            onUseTemplate,
            onEditCombined,
            onOpenAchievements,
            onOpenGroups,
        ),
        notifications = rememberNotificationPermission(notificationsAskedBefore) {
            viewModel.onEvent(GoalsEvent.NotificationPermissionAsked)
        },
        snackbar = snackbar,
        logEntries = logEntries,
        logHistory = logHistory,
    )
}

/** What the Goals tab can open. */
internal data class GoalsActions(
    val onAddRule: (TrackingDomain) -> Unit,
    val onEditRule: (Long) -> Unit,
    val onGrantAccessClick: () -> Unit,
    val onOpenFitness: () -> Unit,
    /** UX-32: an example from the empty state opens the editor prefilled. */
    val onUseTemplate: (GoalTemplate) -> Unit = {},
    /** CMB-05: a combined goal opens its own editor. */
    val onEditCombined: (Long) -> Unit = {},
    /** ACH-04. */
    val onOpenAchievements: () -> Unit = {},
    /** ACH-07. */
    val onOpenGroups: () -> Unit = {},
) {
    /** The editor of [rule]: the combined editor for a combined goal. */
    fun edit(rule: UsageRule) = if (rule.target is RuleTarget.Combined) onEditCombined(rule.id) else onEditRule(rule.id)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Suppress("CyclomaticComplexMethod")
internal fun GoalsContent(
    uiState: GoalsUiState,
    onEvent: (GoalsEvent) -> Unit,
    actions: GoalsActions,
    modifier: Modifier = Modifier,
    notifications: NotificationPermission = NotificationPermission(allowed = true, request = {}),
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    logEntries: List<GoalEntry> = emptyList(),
    logHistory: GoalHistory? = null,
) {
    val success = uiState as? GoalsUiState.Success
    val reordering = success?.reordering == true
    val archivedShown = success?.showsArchived == true
    val combinedTab = success?.tab == GoalsTab.COMBINED
    var adding by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = reordering) { onEvent(GoalsEvent.SetReordering(false)) }
    BackHandler(enabled = archivedShown) { onEvent(GoalsEvent.ShowArchived(false)) }
    // UX-33: the app bar scrolls away with the content and comes back on the first scroll up.
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                TopAppBar(
                    scrollBehavior = scrollBehavior,
                    title = {
                        Text(
                            when {
                                reordering -> "Order"
                                archivedShown -> "Archived goals"
                                else -> "Goals"
                            },
                        )
                    },
                    navigationIcon = {
                        if (archivedShown) {
                            IconButton(onClick = { onEvent(GoalsEvent.ShowArchived(false)) }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = { TopBarActions(success, onEvent, actions) },
                )
                if (success != null && !reordering && !archivedShown) GoalsTabs(success.tab, onEvent)
            }
        },
        floatingActionButton = {
            // UX-32: always here, also when empty, so the main action never moves. UX-10 A: it opens
            // the sheet of blank goals and examples.
            if (success != null && !reordering && !archivedShown) {
                ExtendedFloatingActionButton(
                    // C9: on the Combined tab "Add" combines two goals.
                    onClick = { if (combinedTab) actions.onAddRule(TrackingDomain.COMBINED) else adding = true },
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

            is GoalsUiState.Success -> when {
                uiState.showsArchived -> ArchivedList(uiState.archived, onEvent, actions, Modifier.padding(padding))

                uiState.items.isEmpty() && uiState.completed.isEmpty() && uiState.tab == GoalsTab.COMBINED ->
                    EmptyCombined(Modifier.padding(padding))

                uiState.items.isEmpty() && uiState.completed.isEmpty() ->
                    EmptyGoals(uiState, actions, Modifier.padding(padding))

                uiState.reordering ->
                    ReorderList(uiState.items, { onEvent(GoalsEvent.SaveOrder(it)) }, Modifier.padding(padding))

                else -> RuleList(uiState, onEvent, actions, notifications, Modifier.padding(padding))
            }
        }
    }
    if (adding && success != null) {
        AddGoalSheet(
            domains = success.domains,
            onDismiss = { adding = false },
            onBlank = {
                adding = false
                actions.onAddRule(it)
            },
            onTemplate = {
                adding = false
                actions.onUseTemplate(it)
            },
        )
    }
    success?.logSheet?.let { item ->
        LogSheet(
            item = item,
            entries = logEntries,
            history = logHistory,
            today = success.today,
            onEvent = onEvent,
            onEdit = {
                onEvent(GoalsEvent.ShowLogSheet(null))
                actions.onEditRule(item.rule.id)
            },
        )
    }
}

/** C9: "Goals" and "Combined". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoalsTabs(selected: GoalsTab, onEvent: (GoalsEvent) -> Unit) {
    PrimaryTabRow(selectedTabIndex = selected.ordinal) {
        GoalsTab.entries.forEach { tab ->
            Tab(
                selected = tab == selected,
                onClick = { onEvent(GoalsEvent.SelectTab(tab)) },
                text = { Text(if (tab == GoalsTab.GOALS) "Goals" else "Combined") },
            )
        }
    }
}

/** C9: the Combined tab without combined goals. */
@Composable
private fun EmptyCombined(modifier: Modifier) {
    EmptyState(
        icon = Icons.AutoMirrored.Outlined.AltRoute,
        title = "No combined goals yet",
        body = "Combine two goals so that either one counts, like “5,000 steps or a ride today”. " +
            "Tap Add to choose them.",
        modifier = modifier,
    )
}

/** Reorder, and ⋮ with the archived goals (CUS-10). */
@Composable
private fun TopBarActions(state: GoalsUiState.Success?, onEvent: (GoalsEvent) -> Unit, actions: GoalsActions) {
    var menu by remember { mutableStateOf(false) }
    when {
        state == null || state.showsArchived -> Unit

        state.reordering -> TextButton(onClick = { onEvent(GoalsEvent.SetReordering(false)) }) { Text("Done") }

        else -> {
            if (state.items.size >= 2) {
                IconButton(onClick = { onEvent(GoalsEvent.SetReordering(true)) }) {
                    Icon(Icons.Outlined.SwapVert, contentDescription = "Change order")
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Combine two goals") },
                        onClick = {
                            menu = false
                            actions.onAddRule(TrackingDomain.COMBINED)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Achievements") },
                        onClick = {
                            menu = false
                            actions.onOpenAchievements()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Goal groups") },
                        onClick = {
                            menu = false
                            actions.onOpenGroups()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Archived goals (${state.archived.size})") },
                        onClick = {
                            menu = false
                            onEvent(GoalsEvent.ShowArchived(true))
                        },
                    )
                }
            }
        }
    }
}

/** UX-32: one empty state for every area, with examples from each (Fitness only when turned on). */
@Composable
private fun EmptyGoals(state: GoalsUiState.Success, actions: GoalsActions, modifier: Modifier) {
    EmptyState(
        icon = Icons.Outlined.Flag,
        title = "No goals yet",
        body = "Aim for at least some of what you want more of, like “German learning: at least 2 hours”, " +
            "or at most some of what you want less of, like “Entertainment: at most 1 hour”. " +
            "Steps and rides, vitamins or glasses of water work the same way.",
        content = { TemplateChips(GoalTemplate.shownFor(state.domains), actions.onUseTemplate) },
        modifier = modifier,
    )
}

/** UX-32: "Or start from an example" with one chip per template. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TemplateChips(templates: List<GoalTemplate>, onUse: (GoalTemplate) -> Unit) {
    if (templates.isEmpty()) return
    Text(
        "Or start from an example",
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(top = 8.dp),
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        templates.forEach { template ->
            SuggestionChip(onClick = { onUse(template) }, label = { Text(template.label) })
        }
    }
}

/**
 * Direction B (D-5): banners for the areas that have goals, the tiles of every running goal, then the collapsed
 * "Not today & paused" and "Completed" groups (UX-14 A).
 */
@Composable
private fun RuleList(
    state: GoalsUiState.Success,
    onEvent: (GoalsEvent) -> Unit,
    actions: GoalsActions,
    notifications: NotificationPermission,
    modifier: Modifier = Modifier,
) {
    // CUS-07 (D2): a custom goal opens its log sheet; the editor is one tap further.
    val clicks = TileClicks(
        onOpen = { item ->
            if (item.domain == TrackingDomain.CUSTOM) {
                onEvent(GoalsEvent.ShowLogSheet(item.rule.id))
            } else {
                actions.edit(item.rule)
            }
        },
        onQuickLog = { onEvent(GoalsEvent.QuickLog(it)) },
    )
    var showInactive by rememberSaveable { mutableStateOf(false) }
    var showCompleted by rememberSaveable { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxSize()) {
        if (state.has(TrackingDomain.SCREEN_TIME)) screenTimeBanners(state, onEvent, actions.onGrantAccessClick)
        if (state.has(TrackingDomain.FITNESS)) fitnessBanners(state, actions.onOpenFitness)
        val remindsSomething = state.items.any {
            it.rule.enabled && (it.domain != TrackingDomain.CUSTOM || it.rule.reminderMinute != null)
        }
        if (!notifications.allowed && remindsSomething) {
            item {
                Banner(
                    icon = Icons.Outlined.NotificationsOff,
                    text = "Notifications are off: no alerts or reminders.",
                    action = "Allow",
                    onAction = notifications.request,
                )
            }
        }
        state.history?.let { history -> item(key = "history") { HistoryBanner(history) } }
        // GOAL-13: the tiles answer "how am I doing?" at a glance; a tap opens the goal.
        if (state.hero != null) item(key = "tiles") { GoalTiles(state, clicks) }
        // Nothing runs today: the group is the whole list, so it is open.
        val inactiveOpen = showInactive || state.hero == null
        collapsedSection(
            "Not today & paused",
            state.inactive,
            inactiveOpen,
            { showInactive = !inactiveOpen },
        ) { item -> InactiveRow(item, state.measured(item.domain), clicks) }
        collapsedSection("Completed", state.completed, showCompleted, { showCompleted = !showCompleted }) { item ->
            RuleProgressRow(
                modifier = Modifier.animateItem(),
                progress = item.progress,
                targetName = item.target.name,
                packageName = null,
                categoryColorArgb = null,
                isMissing = false,
                onClick = { clicks.onOpen(item) },
                trailing = {
                    TextButton(onClick = { onEvent(GoalsEvent.DoAgain(item.rule.id)) }) { Text("Do again") }
                },
            )
        }
        item {
            Text(
                "Screen time counts apps that aren't hidden; fitness comes from Health Connect; personal goals are " +
                    "logged by you. Everything stays on this phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            )
        }
    }
}

@Composable
private fun LazyItemScope.InactiveRow(item: RuleProgressItem, measured: Boolean, clicks: TileClicks) {
    RuleProgressRow(
        modifier = Modifier.animateItem(),
        progress = item.progress,
        targetName = item.target.name,
        packageName = item.target.packageName,
        categoryColorArgb = item.target.categoryColorArgb,
        isMissing = item.target.isMissing,
        measured = measured,
        onClick = { clicks.onOpen(item) },
    )
}

/** A heading with the count that opens and closes its rows: "Not today & paused (2)", "Completed (3)". */
private fun LazyListScope.collapsedSection(
    title: String,
    rows: List<RuleProgressItem>,
    expanded: Boolean,
    onToggle: () -> Unit,
    row: @Composable LazyItemScope.(RuleProgressItem) -> Unit,
) {
    if (rows.isEmpty()) return
    item(key = "header-$title") {
        ListItem(
            content = { Text("$title (${rows.size})") },
            trailingContent = {
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                )
            },
            modifier = Modifier
                .clickable(onClickLabel = if (expanded) "Collapse" else "Expand", onClick = onToggle)
                .semantics { heading() },
        )
    }
    if (!expanded) return
    items(rows, key = { "$title-${it.rule.id}" }) { row(it) }
}

/** CUS-10: archived goals with Restore; a tap opens the editor (Delete is there). */
@Composable
private fun ArchivedList(
    archived: List<UsageRule>,
    onEvent: (GoalsEvent) -> Unit,
    actions: GoalsActions,
    modifier: Modifier,
) {
    if (archived.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.Archive,
            title = "No archived goals",
            body = "Archive a personal goal from its editor to hide it and keep what you logged.",
            modifier = modifier,
        )
        return
    }
    LazyColumn(modifier.fillMaxSize()) {
        items(archived, key = { it.id }) { rule ->
            ListItem(
                leadingContent = { RuleTargetIcon(null, null, false, rule.target) },
                content = { Text(if (rule.target is RuleTarget.Combined) combinedName(rule) else rule.customName) },
                supportingContent = { Text(ruleAmountText(rule)) },
                trailingContent = {
                    TextButton(onClick = { onEvent(GoalsEvent.Restore(rule.id)) }) { Text("Restore") }
                },
                modifier = Modifier.animateItem().clickable { actions.edit(rule) },
            )
        }
    }
}

private fun combinedName(rule: UsageRule): String = rule.targetLabel?.takeIf { it.isNotBlank() } ?: "Combined goal"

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

/** GOAL-18 / GOAL-19: the goal history is being worked out; goals work as usual meanwhile. */
@Composable
private fun HistoryBanner(progress: ResultsProgress) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            val verb = if (progress.source == ResultSource.RECALC) "Recalculating" else "Working out"
            Text("$verb your goal history… ${progress.percent} %", style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(
                progress = { progress.percent / 100f },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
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

                hasUsageAccess = true,
                lastRefreshedAt = null,
                isStale = false,
            ),
            onEvent = {},
            actions = GoalsActions({}, {}, {}, {}),
        )
    }
}
