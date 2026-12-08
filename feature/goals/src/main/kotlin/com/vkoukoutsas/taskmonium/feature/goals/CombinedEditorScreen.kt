package com.vkoukoutsas.taskmonium.feature.goals

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.designsystem.component.SwitchListItem
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.ui.RuleTargetIcon
import com.vkoukoutsas.taskmonium.core.ui.ruleAmountText
import java.time.DayOfWeek

@Composable
internal fun CombinedEditorScreen(
    onClose: (message: String?) -> Unit,
    onAddGoal: () -> Unit = {},
    viewModel: CombinedEditorViewModel = hiltViewModel(),
    historyViewModel: GoalHistoryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val history by historyViewModel.history.collectAsStateWithLifecycle()
    val badges by historyViewModel.badges.collectAsStateWithLifecycle()
    val res = LocalResources.current
    LaunchedEffect(viewModel, res) { viewModel.closed.collect { msgRes -> onClose(res.getString(msgRes)) } }
    CombinedEditorContent(
        uiState,
        viewModel::onEvent,
        onClose = { onClose(null) },
        onAddGoal = onAddGoal,
        history = history,
        badges = badges,
    )
}

/** CMB-05: "Either … or …": two goals of any area, a schedule, an optional name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CombinedEditorContent(
    uiState: CombinedEditorUiState,
    onEvent: (CombinedEditorEvent) -> Unit,
    onClose: () -> Unit,
    onAddGoal: () -> Unit = {},
    history: GoalHistory? = null,
    badges: GoalBadges? = null,
) {
    val editing = uiState as? CombinedEditorUiState.Editing
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val close = { if (editing?.isDirty == true) confirmDiscard = true else onClose() }
    BackHandler(enabled = editing?.isDirty == true) { confirmDiscard = true }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (editing?.isNew == false) {
                                R.string.goals_combined_edit_title
                            } else {
                                R.string.goals_combined_new_title
                            },
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = close) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.goals_close))
                    }
                },
                actions = {
                    if (editing != null) {
                        TextButton(onClick = { onEvent(CombinedEditorEvent.Save) }) {
                            Text(stringResource(R.string.goals_save))
                        }
                        if (!editing.isNew) CombinedMenu(editing, onEvent, onDelete = { confirmDelete = true })
                    }
                },
            )
        },
    ) { padding ->
        when (uiState) {
            CombinedEditorUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }

            CombinedEditorUiState.NotFound -> EmptyState(
                icon = Icons.Outlined.Delete,
                title = stringResource(R.string.goals_not_found_title),
                body = stringResource(R.string.goals_not_found_body),
                modifier = Modifier.padding(padding),
            )

            is CombinedEditorUiState.Editing ->
                CombinedForm(uiState, onEvent, onAddGoal, history, badges, contentPadding = padding)
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.goals_combined_delete_title)) },
            text = { Text(stringResource(R.string.goals_combined_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onEvent(CombinedEditorEvent.Delete)
                }) { Text(stringResource(R.string.goals_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.goals_cancel)) }
            },
        )
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.goals_discard_title)) },
            text = { Text(stringResource(R.string.goals_discard_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onClose()
                }) { Text(stringResource(R.string.goals_discard)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) {
                    Text(stringResource(R.string.goals_keep_editing))
                }
            },
        )
    }
}

@Composable
private fun CombinedMenu(
    state: CombinedEditorUiState.Editing,
    onEvent: (CombinedEditorEvent) -> Unit,
    onDelete: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.goals_more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (!state.isArchived) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.goals_archive)) },
                    leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                    onClick = {
                        open = false
                        onEvent(CombinedEditorEvent.Archive)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.goals_delete)) },
                leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
                onClick = {
                    open = false
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun CombinedForm(
    state: CombinedEditorUiState.Editing,
    onEvent: (CombinedEditorEvent) -> Unit,
    onAddGoal: () -> Unit,
    history: GoalHistory?,
    badges: GoalBadges?,
    contentPadding: PaddingValues,
) {
    val form = state.form
    val show = state.showProblems
    val res = LocalResources.current
    Column(
        Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .consumeWindowInsets(contentPadding)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (state.lostPart) Note(stringResource(R.string.goals_combined_lost_part))
        PartsSection(state, onEvent, onAddGoal, showError = show && RuleProblem.INVALID_PARTS in state.problems)
        state.preview(res)?.let { Note(it) }
        PeriodSection(
            period = form.period,
            showError = show && RuleProblem.INVALID_DATES in state.problems,
            onEvent = { onEvent(CombinedEditorEvent.Schedule(it)) },
            allowDated = true,
        )
        RepeatSection(form.period, form.repeat, form.days) { onEvent(CombinedEditorEvent.Schedule(it)) }
        OutlinedTextField(
            value = form.name,
            onValueChange = { onEvent(CombinedEditorEvent.SetName(it)) },
            label = { Text(stringResource(R.string.goals_combined_name_label)) },
            supportingText = { Text(stringResource(R.string.goals_combined_name_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().bringIntoViewOnFocus(),
        )
        // REV-25: the same "More options" as the other editors: days and Paused live there.
        CombinedMoreOptions(state, onEvent)
        history?.let { GoalHistoryCard(it) }
        badges?.let { GoalBadgesCard(it) }
    }
}

/** Days and Paused, folded like the personal goal editor's "More options"; open when one of them is not the default. */
@Composable
private fun CombinedMoreOptions(state: CombinedEditorUiState.Editing, onEvent: (CombinedEditorEvent) -> Unit) {
    val form = state.form
    val daysError = state.showProblems && RuleProblem.NO_ACTIVE_DAYS in state.problems
    val usesDays = form.period == RulePeriod.Daily || form.repeat?.unit == RepeatUnit.DAY
    val customized = !form.enabled || (usesDays && form.days.size < DayOfWeek.entries.size)
    var open by rememberSaveable { mutableStateOf(customized) }
    val expanded = open || daysError
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        ListItem(
            content = { Text(stringResource(R.string.goals_more_options)) },
            supportingContent = { if (!expanded) Text(stringResource(R.string.goals_more_hint_default)) },
            trailingContent = {
                Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
            },
            modifier = Modifier.clickable(
                onClickLabel = stringResource(
                    if (expanded) R.string.goals_hide_more_options else R.string.goals_show_more_options,
                ),
                onClick = { open = !expanded },
            ),
        )
        if (expanded) {
            if (usesDays) DaysSection(form.days, daysError) { onEvent(CombinedEditorEvent.Schedule(it)) }
            SwitchListItem(
                title = stringResource(R.string.goals_paused),
                supportingText = stringResource(R.string.goals_paused_summary),
                checked = !form.enabled,
                onCheckedChange = { onEvent(CombinedEditorEvent.SetEnabled(!it)) },
            )
        }
    }
}

/** "Either" and "or": the two chosen goals are checked; a third one is refused with a hint (REV-25). */
@Composable
private fun PartsSection(
    state: CombinedEditorUiState.Editing,
    onEvent: (CombinedEditorEvent) -> Unit,
    onAddGoal: () -> Unit,
    showError: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionHeader(stringResource(R.string.goals_combined_either_or), inset = false)
        Text(
            stringResource(R.string.goals_combined_either_or_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.choices.size < 2) {
            Text(stringResource(R.string.goals_combined_need_two), style = MaterialTheme.typography.bodyMedium)
            // REV-25: with fewer than two goals the next step is to make one, not to leave and find where.
            OutlinedButton(onClick = onAddGoal) { Text(stringResource(R.string.goals_combined_add_goal)) }
        }
        if (state.partsFullHint) {
            Text(
                stringResource(R.string.goals_combined_parts_full),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        state.choices.forEach { choice ->
            val position = state.form.partUids.indexOf(choice.rule.uid)
            ListItem(
                leadingContent = {
                    RuleTargetIcon(
                        choice.target.packageName,
                        choice.target.categoryColorArgb,
                        choice.target.isMissing,
                        choice.rule.target,
                    )
                },
                content = { Text(choice.target.name) },
                supportingContent = { Text(ruleAmountText(choice.rule)) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (position >= 0) {
                            Text(
                                stringResource(
                                    if (position == 0) {
                                        R.string.goals_combined_first
                                    } else {
                                        R.string.goals_combined_second
                                    },
                                ),
                            )
                        }
                        Checkbox(checked = position >= 0, onCheckedChange = null)
                    }
                },
                modifier = Modifier.toggleable(
                    value = position >= 0,
                    role = Role.Checkbox,
                    onValueChange = { onEvent(CombinedEditorEvent.TogglePart(choice.rule.uid)) },
                ),
            )
        }
        if (showError) {
            Text(stringResource(R.string.goals_combined_error_parts), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun Note(text: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
    }
}
