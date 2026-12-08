@file:Suppress("TooManyFunctions") // one composable per part of the Goals tab

package com.vkoukoutsas.taskmonium.feature.goals

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.domain.RuleTargetInfo
import com.vkoukoutsas.taskmonium.core.model.GoalEntry
import com.vkoukoutsas.taskmonium.core.model.GoalGroup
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
import com.vkoukoutsas.taskmonium.core.ui.RuleHeroRing
import com.vkoukoutsas.taskmonium.core.ui.RuleProgressRow
import com.vkoukoutsas.taskmonium.core.ui.RuleTargetIcon
import com.vkoukoutsas.taskmonium.core.ui.RuleTile
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import com.vkoukoutsas.taskmonium.core.ui.ruleAmountText
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
    val res = LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current
    EditorMessageEffect(editorMessages, snackbar)
    LaunchedEffect(openCombined, lifecycleOwner) {
        if (openCombined) viewModel.onEvent(GoalsEvent.SelectTab(GoalsTab.COMBINED))
    }
    LifecycleResumeEffect(Unit) {
        viewModel.onEvent(GoalsEvent.Resumed)
        onPauseOrDispose { viewModel.onEvent(GoalsEvent.Left) }
    }
    // CUS-06 / UX-31: "Done: Vitamin D · Undo" after a quick log, "Restored …" and "Added … again" likewise.
    LaunchedEffect(viewModel, res) {
        var currentSnackbarJob: Job? = null
        viewModel.messages.collect { message ->
            currentSnackbarJob?.cancel()
            snackbar.currentSnackbarData?.dismiss()
            currentSnackbarJob = launch {
                // ACH-04: a celebration offers "See" (the Achievements page) instead of Undo.
                val action = res.getString(
                    if (message is GoalsMessage.Earned) R.string.goals_see else R.string.goals_undo,
                )
                val duration = if (message is GoalsMessage.Earned) SnackbarDuration.Long else SnackbarDuration.Short
                val result = snackbar.showSnackbar(goalsMessageText(res, message), action, duration = duration)
                if (result == SnackbarResult.ActionPerformed) {
                    message.undo?.let(viewModel::onEvent) ?: onOpenAchievements()
                }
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
                            stringResource(
                                when {
                                    reordering -> R.string.goals_title_order
                                    archivedShown -> R.string.goals_title_archived
                                    else -> R.string.goals_title
                                },
                            ),
                        )
                    },
                    navigationIcon = {
                        if (archivedShown) {
                            IconButton(onClick = { onEvent(GoalsEvent.ShowArchived(false)) }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.goals_back),
                                )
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
                    text = { Text(stringResource(R.string.goals_add)) },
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

                // REV-24: pull down to refresh, like the other tabs (not while dragging goals into order).
                else -> PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = { onEvent(GoalsEvent.Refresh) },
                    modifier = Modifier.padding(padding),
                ) {
                    RuleList(uiState, onEvent, actions, notifications)
                }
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
        val edit = {
            onEvent(GoalsEvent.ShowLogSheet(null))
            actions.edit(item.rule)
        }
        if (item.rule.target is RuleTarget.Custom) {
            LogSheet(
                item = item,
                entries = logEntries,
                history = logHistory,
                today = success.today,
                onEvent = onEvent,
                onEdit = edit,
            )
        } else {
            // REV-25: Screen Time, Fitness and Combined tiles open a read-only detail like the Personal ones.
            GoalDetailSheet(
                item = item,
                today = success.today,
                onDismiss = { onEvent(GoalsEvent.ShowLogSheet(null)) },
                onEdit = edit,
                history = logHistory,
            )
        }
    }
}

/** REV-25: groups as optional filters and a short way to the achievements, on the Goals tab only. */
private fun LazyListScope.groupsAndShortcut(
    state: GoalsUiState.Success,
    onEvent: (GoalsEvent) -> Unit,
    onOpenAchievements: () -> Unit,
) {
    if (state.tab != GoalsTab.GOALS) return
    if (state.groups.isNotEmpty()) {
        item(key = "group-chips") { GroupChips(state.groups, state.activeGroup?.uid, onEvent) }
    }
    item(key = "achievements-shortcut") {
        TextButton(onClick = onOpenAchievements, Modifier.padding(horizontal = 8.dp)) {
            Text(stringResource(R.string.goals_menu_achievements))
        }
    }
}

/** REV-25: "All" and one chip per goal group; a tap on the chosen chip shows all goals again. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupChips(groups: List<GoalGroup>, selected: String?, onEvent: (GoalsEvent) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onEvent(GoalsEvent.SelectGroup(null)) },
            label = { Text(stringResource(R.string.goals_group_all)) },
        )
        groups.forEach { group ->
            FilterChip(
                selected = group.uid == selected,
                onClick = { onEvent(GoalsEvent.SelectGroup(group.uid.takeIf { it != selected })) },
                label = { Text(group.name) },
            )
        }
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
                text = {
                    Text(
                        stringResource(
                            if (tab == GoalsTab.GOALS) R.string.goals_tab_goals else R.string.goals_tab_combined,
                        ),
                    )
                },
            )
        }
    }
}

/** C9: the Combined tab without combined goals. */
@Composable
private fun EmptyCombined(modifier: Modifier) {
    EmptyState(
        icon = Icons.AutoMirrored.Outlined.AltRoute,
        title = stringResource(R.string.goals_empty_combined_title),
        body = stringResource(R.string.goals_empty_combined_body),
        modifier = modifier,
    )
}

/** Reorder, and ⋮ with the archived goals (CUS-10). */
@Composable
private fun TopBarActions(state: GoalsUiState.Success?, onEvent: (GoalsEvent) -> Unit, actions: GoalsActions) {
    var menu by remember { mutableStateOf(false) }
    when {
        state == null || state.showsArchived -> Unit

        state.reordering ->
            TextButton(onClick = { onEvent(GoalsEvent.SetReordering(false)) }) {
                Text(stringResource(R.string.goals_done))
            }

        else -> {
            if (state.items.size >= 2) {
                IconButton(onClick = { onEvent(GoalsEvent.SetReordering(true)) }) {
                    Icon(Icons.Outlined.SwapVert, contentDescription = stringResource(R.string.goals_change_order))
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.goals_more_options))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.goals_menu_combine)) },
                        onClick = {
                            menu = false
                            actions.onAddRule(TrackingDomain.COMBINED)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.goals_menu_achievements)) },
                        onClick = {
                            menu = false
                            actions.onOpenAchievements()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.goals_menu_groups)) },
                        onClick = {
                            menu = false
                            actions.onOpenGroups()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.goals_menu_archived, state.archived.size)) },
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
        title = stringResource(R.string.goals_empty_title),
        body = stringResource(R.string.goals_empty_body),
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
        stringResource(R.string.goals_or_example),
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(top = 8.dp),
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        templates.forEach { template ->
            SuggestionChip(onClick = { onUse(template) }, label = { Text(stringResource(template.labelRes)) })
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
    // CUS-07 (D2) and REV-25: every goal opens its sheet (log or read-only detail); the editor is one tap further.
    val clicks = TileClicks(
        onOpen = { item -> onEvent(GoalsEvent.ShowLogSheet(item.rule.id)) },
        onQuickLog = { onEvent(GoalsEvent.QuickLog(it)) },
    )
    val res = LocalResources.current
    var showInactive by rememberSaveable { mutableStateOf(false) }
    var showCompleted by rememberSaveable { mutableStateOf(false) }
    val hero = state.hero
    val columns = tileColumns(LocalDensity.current.fontScale)
    val besideHero = remember(hero, state.tiles, columns) {
        if (hero != null && columns > 1) state.tiles.take(TILES_BESIDE_HERO) else emptyList()
    }
    val restRows = remember(hero, state.tiles, besideHero.size, columns) {
        if (hero == null) emptyList() else state.tiles.drop(besideHero.size).chunked(columns)
    }
    LazyColumn(modifier.fillMaxSize()) {
        if (state.has(TrackingDomain.SCREEN_TIME)) screenTimeBanners(res, state, onEvent, actions.onGrantAccessClick)
        if (state.has(TrackingDomain.FITNESS)) fitnessBanners(res, state, actions.onOpenFitness)
        val remindsSomething = state.items.any {
            it.rule.enabled && (it.domain != TrackingDomain.CUSTOM || it.rule.reminderMinute != null)
        }
        if (!notifications.allowed && remindsSomething) {
            item {
                Banner(
                    icon = Icons.Outlined.NotificationsOff,
                    text = stringResource(R.string.goals_banner_notifications_off),
                    action = stringResource(R.string.goals_allow),
                    onAction = notifications.request,
                )
            }
        }
        state.history?.let { history -> item(key = "history") { HistoryBanner(history) } }
        groupsAndShortcut(state, onEvent, actions.onOpenAchievements)
        // GOAL-13: the tiles answer "how am I doing?" at a glance; a tap opens the goal.
        if (hero != null) {
            goalTileRows(
                state = state,
                hero = hero,
                besideHero = besideHero,
                restRows = restRows,
                columns = columns,
                clicks = clicks,
                res = res,
            )
        }
        // Nothing runs today: the group is the whole list, so it is open.
        val inactiveOpen = showInactive || state.hero == null
        collapsedSection(
            "inactive",
            res.getString(R.string.goals_section_inactive),
            state.inactive,
            inactiveOpen,
            { showInactive = !inactiveOpen },
        ) { item -> InactiveRow(item, state.measured(item.domain), clicks) }
        collapsedSection(
            "completed",
            res.getString(R.string.goals_section_completed),
            state.completed,
            showCompleted,
            { showCompleted = !showCompleted },
        ) { item ->
            RuleProgressRow(
                modifier = Modifier.animateItem(),
                progress = item.progress,
                targetName = item.target.name,
                packageName = null,
                categoryColorArgb = null,
                isMissing = false,
                onClick = { clicks.onOpen(item) },
                trailing = {
                    TextButton(onClick = { onEvent(GoalsEvent.DoAgain(item.rule.id)) }) {
                        Text(stringResource(R.string.goals_do_again))
                    }
                },
            )
        }
        item {
            Text(
                stringResource(R.string.goals_footnote),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            )
        }
    }
}

@Suppress("LongParameterList")
private fun LazyListScope.goalTileRows(
    state: GoalsUiState.Success,
    hero: RuleProgressItem,
    besideHero: List<RuleProgressItem>,
    restRows: List<List<RuleProgressItem>>,
    columns: Int,
    clicks: TileClicks,
    res: android.content.res.Resources,
) {
    val halfGap = (TILE_GAP_DP / 2).dp
    val heroBottom = if (restRows.isEmpty()) 8.dp else halfGap
    item(key = "hero-${hero.rule.id}") {
        val rowModifier = Modifier.animateItem().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = heroBottom)
        if (columns == 1) {
            RuleHeroRing(
                hero.shownProgress(state),
                hero.tileTarget(res),
                onClick = { clicks.onOpen(hero) },
                modifier = rowModifier.fillMaxWidth(),
                onQuickLog = hero.quickLog(clicks),
                gain = state.heroGain,
            )
        } else {
            Row(
                rowModifier.height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(TILE_GAP_DP.dp),
            ) {
                RuleHeroRing(
                    hero.shownProgress(state),
                    hero.tileTarget(res),
                    onClick = { clicks.onOpen(hero) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onQuickLog = hero.quickLog(clicks),
                    gain = state.heroGain,
                    fixedHeight = true,
                )
                if (besideHero.isNotEmpty()) {
                    Column(
                        Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(TILE_GAP_DP.dp),
                    ) {
                        besideHero.forEach {
                            GoalTileItem(it, state, clicks, res, Modifier.weight(1f).fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
    itemsIndexed(
        restRows,
        key = { _, row -> "tile-row-" + row.joinToString("-") { it.rule.id.toString() } },
    ) { index, row ->
        val bottom = if (index == restRows.lastIndex) 8.dp else halfGap
        Row(
            Modifier
                .animateItem()
                .padding(start = 16.dp, end = 16.dp, top = halfGap, bottom = bottom)
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(TILE_GAP_DP.dp),
        ) {
            row.forEach { GoalTileItem(it, state, clicks, res, Modifier.weight(1f).fillMaxHeight()) }
            if (row.size < columns) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun GoalTileItem(
    item: RuleProgressItem,
    state: GoalsUiState.Success,
    clicks: TileClicks,
    res: android.content.res.Resources,
    modifier: Modifier,
) {
    RuleTile(
        item.shownProgress(state),
        item.tileTarget(res),
        onClick = { clicks.onOpen(item) },
        modifier = modifier,
        onQuickLog = item.quickLog(clicks),
    )
}

private fun RuleProgressItem.shownProgress(state: GoalsUiState.Success): RuleProgress =
    if (state.measured(domain)) progress else progress.copy(hasData = false)

private fun RuleProgressItem.quickLog(clicks: TileClicks): (() -> Unit)? =
    if (domain == TrackingDomain.CUSTOM) ({ clicks.onQuickLog(rule.id) }) else null

private const val TILE_GAP_DP = 12
private const val TILES_BESIDE_HERO = 2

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
@Suppress("LongParameterList")
private fun LazyListScope.collapsedSection(
    sectionKey: String,
    title: String,
    rows: List<RuleProgressItem>,
    expanded: Boolean,
    onToggle: () -> Unit,
    row: @Composable LazyItemScope.(RuleProgressItem) -> Unit,
) {
    if (rows.isEmpty()) return
    item(key = "header-$sectionKey") {
        val actionLabel = stringResource(if (expanded) R.string.goals_collapse else R.string.goals_expand)
        ListItem(
            content = { Text(stringResource(R.string.goals_section_count, title, rows.size)) },
            trailingContent = {
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                )
            },
            modifier = Modifier
                .clickable(onClickLabel = actionLabel, onClick = onToggle)
                .semantics { heading() },
        )
    }
    if (!expanded) return
    items(rows, key = { "$sectionKey-${it.rule.id}" }) { row(it) }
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
            title = stringResource(R.string.goals_archived_empty_title),
            body = stringResource(R.string.goals_archived_empty_body),
            modifier = modifier,
        )
        return
    }
    val res = LocalResources.current
    LazyColumn(modifier.fillMaxSize()) {
        items(archived, key = { it.id }) { rule ->
            ListItem(
                leadingContent = { RuleTargetIcon(null, null, false, rule.target) },
                content = {
                    val label = if (rule.target is RuleTarget.Combined) {
                        combinedName(res, rule)
                    } else {
                        rule.customName
                    }
                    Text(label)
                },
                supportingContent = { Text(ruleAmountText(rule)) },
                trailingContent = {
                    TextButton(onClick = { onEvent(GoalsEvent.Restore(rule.id)) }) {
                        Text(stringResource(R.string.goals_restore))
                    }
                },
                modifier = Modifier.animateItem().clickable { actions.edit(rule) },
            )
        }
    }
}

private fun combinedName(res: android.content.res.Resources, rule: UsageRule): String =
    rule.targetLabel?.takeIf { it.isNotBlank() } ?: res.getString(R.string.goals_combined_default_name)

private fun LazyListScope.screenTimeBanners(
    res: android.content.res.Resources,
    state: GoalsUiState.Success,
    onEvent: (GoalsEvent) -> Unit,
    onGrantAccessClick: () -> Unit,
) {
    when {
        !state.hasUsageAccess -> item {
            Banner(
                icon = Icons.Outlined.Lock,
                text = res.getString(R.string.goals_banner_no_usage_access),
                action = res.getString(R.string.goals_allow),
                onAction = onGrantAccessClick,
            )
        }

        state.isStale -> item {
            val text = state.lastRefreshedAt?.let {
                res.getString(R.string.goals_banner_stale_since, formatTimeOfDay(it))
            } ?: res.getString(R.string.goals_banner_stale)
            Banner(
                icon = Icons.Outlined.Schedule,
                text = text,
                action = res.getString(R.string.goals_retry),
                onAction = { onEvent(GoalsEvent.Refresh) },
            )
        }
    }
}

/** FIT-13: Health Connect not connected, no background access, a failed sync, the history import. */
private fun LazyListScope.fitnessBanners(
    res: android.content.res.Resources,
    state: GoalsUiState.Success,
    onOpenFitness: () -> Unit,
) {
    val fitness = state.fitness ?: return
    val permissions = fitness.permissions
    val banner: Triple<ImageVector, String, String>? = when {
        !fitness.connected -> Triple(
            Icons.Outlined.LinkOff,
            res.getString(R.string.goals_banner_hc_disconnected),
            res.getString(R.string.goals_connect),
        )

        permissions.backgroundAvailable && !permissions.background -> Triple(
            Icons.Outlined.Schedule,
            res.getString(R.string.goals_banner_hc_no_background),
            res.getString(R.string.goals_fix),
        )

        fitness.lastSyncFailed -> Triple(
            Icons.Outlined.ErrorOutline,
            res.getString(R.string.goals_banner_hc_failed),
            res.getString(R.string.goals_open),
        )

        fitness.import.running -> Triple(
            Icons.Outlined.Schedule,
            res.getString(R.string.goals_banner_hc_importing),
            res.getString(R.string.goals_open),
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
            val textRes = if (progress.source == ResultSource.RECALC) {
                R.string.goals_history_recalculating
            } else {
                R.string.goals_history_working_out
            }
            Text(stringResource(textRes, progress.percent), style = MaterialTheme.typography.bodyMedium)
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
