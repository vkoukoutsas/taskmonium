package com.vkoukoutsas.taskmonium.feature.goals

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.ui.RuleTargetIcon

@Composable
internal fun CombinedEditorScreen(
    onClose: (message: String?) -> Unit,
    viewModel: CombinedEditorViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.closed.collect { onClose(it) } }
    CombinedEditorContent(uiState, viewModel::onEvent, onClose = { onClose(null) })
}

/** CMB-05: "Either … or …": two goals of any area, a schedule, an optional name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CombinedEditorContent(
    uiState: CombinedEditorUiState,
    onEvent: (CombinedEditorEvent) -> Unit,
    onClose: () -> Unit,
) {
    val editing = uiState as? CombinedEditorUiState.Editing
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val close = { if (editing?.isDirty == true) confirmDiscard = true else onClose() }
    BackHandler(enabled = editing?.isDirty == true) { confirmDiscard = true }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (editing?.isNew == false) "Edit combined goal" else "New combined goal") },
                navigationIcon = {
                    IconButton(onClick = close) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                },
                actions = {
                    if (editing != null) {
                        TextButton(onClick = { onEvent(CombinedEditorEvent.Save) }) { Text("Save") }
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
                title = "This goal no longer exists",
                body = "It was deleted.",
                modifier = Modifier.padding(padding),
            )

            is CombinedEditorUiState.Editing -> CombinedForm(uiState, onEvent, Modifier.padding(padding))
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this combined goal?") },
            text = { Text("Its two goals stay as they are.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onEvent(CombinedEditorEvent.Delete)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard changes?") },
            text = { Text("Your edits will be lost.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onClose()
                }) { Text("Discard") }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") } },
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
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More options") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (!state.isArchived) {
                DropdownMenuItem(
                    text = { Text("Archive") },
                    leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                    onClick = {
                        open = false
                        onEvent(CombinedEditorEvent.Archive)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("Delete") },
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
    modifier: Modifier,
) {
    val form = state.form
    val show = state.showProblems
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (state.lostPart) {
            Note("One of its goals was deleted, so it is paused. Choose another goal and turn it on again.")
        }
        PartsSection(state, onEvent, showError = show && RuleProblem.INVALID_PARTS in state.problems)
        state.preview?.let { Note(it) }
        PeriodSection(
            period = form.period,
            showError = show && RuleProblem.INVALID_DATES in state.problems,
            onEvent = { onEvent(CombinedEditorEvent.Schedule(it)) },
            allowDated = true,
        )
        RepeatSection(form.period, form.repeat, form.days) { onEvent(CombinedEditorEvent.Schedule(it)) }
        if (form.period == RulePeriod.Daily || form.repeat?.unit == RepeatUnit.DAY) {
            DaysSection(form.days, show && RuleProblem.NO_ACTIVE_DAYS in state.problems) {
                onEvent(CombinedEditorEvent.Schedule(it))
            }
        }
        OutlinedTextField(
            value = form.name,
            onValueChange = { onEvent(CombinedEditorEvent.SetName(it)) },
            label = { Text("Name (optional)") },
            supportingText = { Text("Without a name it is called after its goals.") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().toggleable(
                value = form.enabled,
                role = Role.Switch,
                onValueChange = { onEvent(CombinedEditorEvent.SetEnabled(it)) },
            ),
        ) {
            Text("On", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = form.enabled, onCheckedChange = null)
        }
    }
}

/** "Either" and "or": the two chosen goals are checked; a third tap replaces the first. */
@Composable
private fun PartsSection(
    state: CombinedEditorUiState.Editing,
    onEvent: (CombinedEditorEvent) -> Unit,
    showError: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionHeader("Either … or …", inset = false)
        Text(
            "Met when either goal is met, each over this goal's days with its own amount. " +
                "Editing a goal here changes this one too. Their own reminders pause while this goal is on.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.choices.size < 2) {
            Text(
                "Add at least two “at least” goals first, such as 5,000 steps a day and a ride a day.",
                style = MaterialTheme.typography.bodyMedium,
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
                supportingContent = { Text(choice.amountText) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (position >= 0) Text(if (position == 0) "Either" else "or")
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
        if (showError) Text("Choose two different goals", color = MaterialTheme.colorScheme.error)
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
