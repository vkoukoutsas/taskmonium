@file:Suppress("TooManyFunctions") // one composable per part of the Goals tab

package com.vkoukoutsas.taskmonium.feature.goals

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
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
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.domain.RuleTargetInfo
import com.vkoukoutsas.taskmonium.core.model.GoalEntry
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.customName
import com.vkoukoutsas.taskmonium.core.ui.EditorMessageEffect
import com.vkoukoutsas.taskmonium.core.ui.QuickLogButton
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
    editorMessages: SavedStateHandle? = null,
    viewModel: GoalsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val logEntries by viewModel.logEntries.collectAsStateWithLifecycle()
    val notificationsAskedBefore by viewModel.notificationPermissionAsked.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    EditorMessageEffect(editorMessages, snackbar)
    LifecycleResumeEffect(Unit) {
        viewModel.onEvent(GoalsEvent.Resumed)
        onPauseOrDispose { }
    }
    // CUS-06 / UX-31: "Done: Vitamin D · Undo" after a quick log, "Restored …" and "Added … again" likewise.
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message.text, "Undo", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) viewModel.onEvent(message.undo)
        }
    }
    GoalsContent(
        uiState,
        viewModel::onEvent,
        GoalsActions(onAddRule, onEditRule, onGrantAccessClick, onOpenFitness, onUseTemplate),
        notifications = rememberNotificationPermission(notificationsAskedBefore) {
            viewModel.onEvent(GoalsEvent.NotificationPermissionAsked)
        },
        snackbar = snackbar,
        logEntries = logEntries,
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
)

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
) {
    val success = uiState as? GoalsUiState.Success
    val reordering = success?.reordering == true
    val archivedShown = success?.showsArchived == true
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
                    actions = { TopBarActions(success, onEvent) },
                )
                if (success?.showsDomainTabs == true && !archivedShown) DomainTabs(success, onEvent)
            }
        },
        floatingActionButton = {
            // UX-32: always here, also on an empty tab, so the main action never moves.
            if (success != null && !reordering && !archivedShown) {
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

            is GoalsUiState.Success -> when {
                uiState.showsArchived -> ArchivedList(uiState.archived, onEvent, actions, Modifier.padding(padding))

                uiState.items.isEmpty() && uiState.completed.isEmpty() ->
                    EmptyGoals(uiState, actions, Modifier.padding(padding))

                uiState.reordering ->
                    ReorderList(uiState.items, { onEvent(GoalsEvent.SaveOrder(it)) }, Modifier.padding(padding))

                else -> RuleList(uiState, onEvent, actions, notifications, Modifier.padding(padding))
            }
        }
    }
    success?.logSheet?.let { item ->
        LogSheet(
            item = item,
            entries = logEntries,
            today = success.today,
            onEvent = onEvent,
            onEdit = {
                onEvent(GoalsEvent.ShowLogSheet(null))
                actions.onEditRule(item.rule.id)
            },
        )
    }
}

/** Reorder and, on the Personal tab, ⋮ with the archived goals (CUS-10). */
@Composable
private fun TopBarActions(state: GoalsUiState.Success?, onEvent: (GoalsEvent) -> Unit) {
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
            if (state.isPersonal) {
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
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
}

/** FIT-13 / CUS-01: "Screen time | Fitness | Personal", remembered by the view model. */
@Composable
private fun DomainTabs(state: GoalsUiState.Success, onEvent: (GoalsEvent) -> Unit) {
    val domains = state.domains
    PrimaryTabRow(selectedTabIndex = domains.indexOf(state.domain).coerceAtLeast(0)) {
        domains.forEach { option ->
            Tab(
                selected = option == state.domain,
                onClick = { onEvent(GoalsEvent.SelectDomain(option)) },
                text = {
                    Text(
                        when (option) {
                            TrackingDomain.SCREEN_TIME -> "Screen time"
                            TrackingDomain.FITNESS -> "Fitness"
                            TrackingDomain.CUSTOM -> "Personal"
                        },
                    )
                },
            )
        }
    }
}

@Composable
private fun EmptyGoals(state: GoalsUiState.Success, actions: GoalsActions, modifier: Modifier) {
    val domain = state.domain
    // UX-32: the FAB adds; the examples below show every area that can be tracked, this tab's first.
    val examples: @Composable ColumnScope.() -> Unit = {
        TemplateChips(GoalTemplate.shownFor(domain, state.domains), actions.onUseTemplate)
    }
    if (domain == TrackingDomain.CUSTOM) {
        EmptyState(
            icon = Icons.Outlined.TaskAlt,
            title = "No personal goals yet",
            body = "Track anything you want to do: “Take vitamin D every day”, “Call mum once a week”, " +
                "“8 glasses of water a day” or “Read 20 books”. Tick it off or log an amount with one tap.",
            content = examples,
            modifier = modifier,
        )
    } else if (domain == TrackingDomain.FITNESS) {
        EmptyState(
            icon = Icons.AutoMirrored.Outlined.DirectionsWalk,
            title = "No fitness goals yet",
            body = "Set a goal for steps, like “8,000 steps a day”, or for walks, hikes and rides, like " +
                "“3 rides a week”. Weekly and monthly goals let a lazy day be made up later.",
            content = examples,
            modifier = modifier,
        )
    } else {
        EmptyState(
            icon = Icons.Outlined.Flag,
            title = "No goals or limits yet",
            body = "Set a minimum for what you want more of, like “German learning: at least 2 hours”, " +
                "or a limit for what you want less of, like “Entertainment: at most 1 hour”. " +
                "Per app or per category.",
            content = examples,
            modifier = modifier,
        )
    }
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

@Composable
@Suppress("CyclomaticComplexMethod")
private fun RuleList(
    state: GoalsUiState.Success,
    onEvent: (GoalsEvent) -> Unit,
    actions: GoalsActions,
    notifications: NotificationPermission,
    modifier: Modifier = Modifier,
) {
    val measured = state.measured
    // CUS-07 (D2): a custom goal opens its log sheet; the editor is one tap further.
    val clicks = TileClicks(
        onOpen = { item ->
            if (item.domain == TrackingDomain.CUSTOM) {
                onEvent(GoalsEvent.ShowLogSheet(item.rule.id))
            } else {
                actions.onEditRule(item.rule.id)
            }
        },
        onQuickLog = { onEvent(GoalsEvent.QuickLog(it)) },
    )
    var showCompleted by rememberSaveable { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxSize()) {
        when (state.domain) {
            TrackingDomain.FITNESS -> fitnessBanners(state, actions.onOpenFitness)
            TrackingDomain.SCREEN_TIME -> screenTimeBanners(state, onEvent, actions.onGrantAccessClick)
            TrackingDomain.CUSTOM -> Unit
        }
        val remindsSomething = state.items.any {
            it.rule.enabled && (it.domain != TrackingDomain.CUSTOM || it.rule.reminderMinute != null)
        }
        if (!notifications.allowed && remindsSomething) {
            item {
                Banner(
                    icon = Icons.Outlined.NotificationsOff,
                    text = "Notifications are off: no limit alerts or goal reminders.",
                    action = "Allow",
                    onAction = notifications.request,
                )
            }
        }
        if (measured && state.items.isNotEmpty()) {
            item(key = "summary") { Summary(state) }
            // GOAL-13: the tiles answer "how am I doing?" at a glance; the list below keeps details and editing.
            item(key = "tiles") { GoalTiles(state, clicks) }
        }
        if (state.isPersonal) {
            section("Today", state.recurring, measured, clicks)
            section("One-off", state.oneOff, measured, clicks)
        } else {
            section("Limits", state.limits, measured, clicks)
            section("Goals", state.goals, measured, clicks)
        }
        section("Not active today", state.notToday, measured, clicks)
        section("Paused", state.paused, measured, clicks)
        completedSection(state.completed, showCompleted, { showCompleted = !showCompleted }, onEvent, clicks)
        item {
            Text(
                when (state.domain) {
                    TrackingDomain.FITNESS ->
                        "Steps, walks, hikes and rides from Health Connect. An activity recorded by two apps " +
                            "counts once."

                    TrackingDomain.SCREEN_TIME ->
                        "Today's usage of apps that aren't hidden. An app's minutes count for its own rules, its " +
                            "category's rules and all screen time."

                    TrackingDomain.CUSTOM ->
                        "Logged by you and kept on this phone. Tap a goal to log an amount, change a day or edit it."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            )
        }
    }
}

/** CUS-10 (D5): one-off goals done on an earlier day, collapsed, with "Do again". */
private fun LazyListScope.completedSection(
    completed: List<RuleProgressItem>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onEvent: (GoalsEvent) -> Unit,
    clicks: TileClicks,
) {
    if (completed.isEmpty()) return
    item(key = "header-completed") {
        ListItem(
            content = { Text("Completed (${completed.size})") },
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
    items(completed, key = { "completed-${it.rule.id}" }) { item ->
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
                content = { Text(rule.customName) },
                supportingContent = { Text(ruleAmountText(rule)) },
                trailingContent = {
                    TextButton(onClick = { onEvent(GoalsEvent.Restore(rule.id)) }) { Text("Restore") }
                },
                modifier = Modifier.animateItem().clickable { actions.onEditRule(rule.id) },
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
    clicks: TileClicks,
) {
    if (items.isEmpty()) return
    item(key = "header-$title") {
        SectionHeader(title)
    }
    items(items, key = { "$title-${it.rule.id}" }) { item ->
        RuleProgressRow(
            modifier = Modifier.animateItem(),
            progress = item.progress,
            targetName = item.target.name,
            packageName = item.target.packageName,
            categoryColorArgb = item.target.categoryColorArgb,
            isMissing = item.target.isMissing,
            measured = measured,
            onClick = { clicks.onOpen(item) },
            trailing = if (item.domain == TrackingDomain.CUSTOM) {
                { QuickLogButton(item.progress, item.target.name, { clicks.onQuickLog(item.rule.id) }) }
            } else {
                null
            },
        )
    }
}

@Composable
private fun Summary(state: GoalsUiState.Success) {
    val personal = state.isPersonal
    val parts = listOfNotNull(
        state.limits.takeIf { it.isNotEmpty() }?.let {
            "${state.limitsRespected} of ${it.size} " + if (personal) "kept under" else "limits respected"
        },
        state.goals.takeIf { it.isNotEmpty() }?.let {
            "${state.goalsReached} of ${it.size} " + if (personal) "done" else "goals reached"
        },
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
