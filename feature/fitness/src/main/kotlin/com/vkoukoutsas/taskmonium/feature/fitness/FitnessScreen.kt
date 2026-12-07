package com.vkoukoutsas.taskmonium.feature.fitness

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.model.ActivityCluster
import com.vkoukoutsas.taskmonium.core.ui.EditorMessageEffect
import com.vkoukoutsas.taskmonium.core.ui.PeriodNavigator
import com.vkoukoutsas.taskmonium.core.ui.PeriodPickerDialog
import com.vkoukoutsas.taskmonium.core.ui.PeriodSelector
import com.vkoukoutsas.taskmonium.core.ui.RuleProgressRow
import com.vkoukoutsas.taskmonium.core.ui.rememberHealthConnectPermissionRequest
import kotlinx.coroutines.launch

@Composable
internal fun FitnessScreen(
    onActivityClick: (id: String) -> Unit,
    onEditRule: (ruleId: Long) -> Unit,
    onAddGoal: () -> Unit,
    editorMessages: SavedStateHandle? = null,
    viewModel: FitnessViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    EditorMessageEffect(editorMessages, snackbar)
    LifecycleResumeEffect(Unit) {
        viewModel.onEvent(FitnessEvent.Resumed)
        onPauseOrDispose { }
    }
    val scope = rememberCoroutineScope()
    val request = rememberHealthConnectPermissionRequest { viewModel.onEvent(FitnessEvent.PermissionsChanged) }
    FitnessContent(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onConnect = { scope.launch { request(viewModel.permissionsToRequest()) } },
        onActivityClick = onActivityClick,
        onEditRule = onEditRule,
        onAddGoal = onAddGoal,
        snackbar = snackbar,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FitnessContent(
    uiState: FitnessUiState,
    onEvent: (FitnessEvent) -> Unit,
    onConnect: () -> Unit,
    onActivityClick: (String) -> Unit,
    onEditRule: (Long) -> Unit,
    onAddGoal: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    var showPicker by rememberSaveable { mutableStateOf(false) }
    // UX-33: the app bar scrolls away with the content and comes back on the first scroll up.
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            // UX-03: no refresh icon. Pull-to-refresh and the status banner's Retry remain, and TalkBack gets a
            // "Refresh" action on the list.
            TopAppBar(
                scrollBehavior = scrollBehavior,
                title = { Text(stringResource(R.string.fitness_title)) },
            )
        },
    ) { padding ->
        when (uiState) {
            FitnessUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }

            is FitnessUiState.Success -> when {
                !uiState.status.enabled -> EmptyState(
                    icon = Icons.AutoMirrored.Outlined.DirectionsWalk,
                    title = stringResource(R.string.fitness_off_title),
                    body = stringResource(R.string.fitness_off_body),
                    actionLabel = stringResource(R.string.fitness_turn_on),
                    onAction = { onEvent(FitnessEvent.EnableFitness) },
                    modifier = Modifier.padding(padding),
                )

                uiState.status.needsHealthConnectApp() || uiState.showsConnect -> ConnectState(
                    status = uiState.status,
                    onConnect = onConnect,
                    modifier = Modifier.padding(padding),
                )

                else -> {
                    val refreshLabel = stringResource(R.string.fitness_refresh)
                    PullToRefreshBox(
                        isRefreshing = uiState.isSyncing,
                        onRefresh = { onEvent(FitnessEvent.Refresh) },
                        modifier = Modifier.padding(padding).semantics {
                            customActions = listOf(
                                CustomAccessibilityAction(refreshLabel) {
                                    onEvent(FitnessEvent.Refresh)
                                    true
                                },
                            )
                        },
                    ) {
                        FitnessList(uiState, onEvent, onConnect, onActivityClick, onEditRule, onAddGoal) {
                            showPicker = true
                        }
                    }
                    if (showPicker) {
                        PeriodPickerDialog(
                            period = uiState.period,
                            today = uiState.today,
                            firstRecordedDay = uiState.summary.firstDataDay,
                            onSelect = {
                                onEvent(FitnessEvent.SelectPeriod(it))
                                showPicker = false
                            },
                            onDismiss = { showPicker = false },
                        )
                    }
                }
            }
        }
    }
}

@Suppress("LongParameterList") // the list's callbacks
@Composable
private fun FitnessList(
    state: FitnessUiState.Success,
    onEvent: (FitnessEvent) -> Unit,
    onConnect: () -> Unit,
    onActivityClick: (String) -> Unit,
    onEditRule: (Long) -> Unit,
    onAddGoal: () -> Unit,
    onPickPeriod: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize()) {
        statusBanners(state.status, state.today, onConnect, onRetry = { onEvent(FitnessEvent.Refresh) })
        item {
            PeriodSelector(
                selected = state.period.kind,
                onSelect = { onEvent(FitnessEvent.SelectKind(it)) },
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        item {
            PeriodNavigator(
                period = state.period,
                today = state.today,
                canGoBack = state.canGoBack,
                canGoForward = state.canGoForward,
                onPrevious = { onEvent(FitnessEvent.Previous) },
                onNext = { onEvent(FitnessEvent.Next) },
                onNow = { onEvent(FitnessEvent.GoToNow) },
                onTitleClick = onPickPeriod,
            )
        }
        item { ViewChips(state.view) { onEvent(FitnessEvent.SelectView(it)) } }
        item { FitnessTotalCard(state) }
        goalsSection(state.goals, onEditRule, onAddGoal)
        activitiesSection(state, onActivityClick)
        item { SyncStatusLine(state.status, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp)) }
    }
}

@Composable
private fun ViewChips(selected: FitnessView, onSelect: (FitnessView) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FitnessView.entries.forEach { view ->
            FilterChip(
                selected = view == selected,
                onClick = { onSelect(view) },
                label = { Text(stringResource(view.label)) },
            )
        }
    }
}

private fun LazyListScope.goalsSection(goals: List<RuleProgressItem>, onEditRule: (Long) -> Unit, onAdd: () -> Unit) {
    item(key = "goals-header") {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp),
        ) {
            SectionHeader(stringResource(R.string.fitness_goals_today), Modifier.weight(1f), inset = false)
            TextButton(onClick = onAdd) { Text(stringResource(R.string.fitness_add_goal)) }
        }
    }
    if (goals.isEmpty()) {
        item(key = "goals-empty") {
            Text(
                stringResource(R.string.fitness_goals_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
    items(goals, key = { "goal-${it.rule.id}" }) { item ->
        RuleProgressRow(
            modifier = Modifier.animateItem(),
            progress = item.progress,
            targetName = item.target.name,
            packageName = null,
            categoryColorArgb = null,
            isMissing = false,
            onClick = { onEditRule(item.rule.id) },
        )
    }
}

private fun LazyListScope.activitiesSection(state: FitnessUiState.Success, onActivityClick: (String) -> Unit) {
    val activities = state.activities
    item(key = "activities-header") { SectionHeader(stringResource(R.string.fitness_rides)) }
    if (activities.isEmpty()) {
        item(key = "activities-empty") {
            Text(
                stringResource(R.string.fitness_rides_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
    items(activities, key = { "activity-${it.primary.id}" }) { cluster ->
        ActivityRow(cluster, state.today, Modifier.animateItem().clickable { onActivityClick(cluster.primary.id) })
    }
    hiddenSection(state, onActivityClick)
}

/** FIT-19: hidden rides of this period, so they can be opened and shown again. */
private fun LazyListScope.hiddenSection(state: FitnessUiState.Success, onActivityClick: (String) -> Unit) {
    val hidden = state.hiddenActivities
    if (hidden.isEmpty()) return
    item(key = "hidden-header") { SectionHeader(hiddenHeader(LocalResources.current, hidden.size)) }
    items(hidden, key = { "hidden-${it.id}" }) { session ->
        ActivityRow(
            ActivityCluster(listOf(session)),
            state.today,
            Modifier.animateItem().clickable { onActivityClick(session.id) },
        )
    }
}
