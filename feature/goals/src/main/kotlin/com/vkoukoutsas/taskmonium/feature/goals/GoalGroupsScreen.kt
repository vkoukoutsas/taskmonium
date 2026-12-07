package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.model.GoalGroup

@Composable
internal fun GoalGroupsScreen(onBack: () -> Unit, viewModel: GoalGroupsViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    GoalGroupsContent(uiState, viewModel::onEvent, onBack)
}

/** ACH-07: the user's goal groups ("Morning routine"); each earns perfect days of its own (ACH-03). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoalGroupsContent(uiState: GoalGroupsUiState, onEvent: (GoalGroupsEvent) -> Unit, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.goals_groups_title)) },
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
        floatingActionButton = {
            if (uiState is GoalGroupsUiState.Success) {
                ExtendedFloatingActionButton(
                    onClick = { onEvent(GoalGroupsEvent.New) },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.goals_groups_new)) },
                )
            }
        },
    ) { padding ->
        when (uiState) {
            GoalGroupsUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }

            is GoalGroupsUiState.Success -> {
                if (uiState.groups.isEmpty()) {
                    EmptyState(
                        icon = Icons.Outlined.Folder,
                        title = stringResource(R.string.goals_groups_empty_title),
                        body = stringResource(R.string.goals_groups_empty_body),
                        modifier = Modifier.padding(padding),
                    )
                } else {
                    GroupList(uiState, onEvent, Modifier.padding(padding))
                }
                uiState.draft?.let { GroupDialog(it, uiState.goals, onEvent) }
                uiState.confirmDelete?.let { group ->
                    DeleteGroupDialog(
                        groupName = group.name,
                        onConfirm = { onEvent(GoalGroupsEvent.Delete(group.uid)) },
                        onDismiss = { onEvent(GoalGroupsEvent.DismissDelete) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupList(state: GoalGroupsUiState.Success, onEvent: (GoalGroupsEvent) -> Unit, modifier: Modifier) {
    val res = LocalResources.current
    LazyColumn(modifier.fillMaxSize()) {
        items(state.groups, key = GoalGroup::uid) { group ->
            ListItem(
                leadingContent = { Icon(Icons.Outlined.Folder, contentDescription = null) },
                content = { Text(group.name) },
                supportingContent = { Text(state.membersText(res, group)) },
                modifier = Modifier.clickable { onEvent(GoalGroupsEvent.Edit(group.uid)) },
            )
        }
    }
}

/** Name and goals of a new or existing group; Delete for an existing one. */
@Composable
private fun GroupDialog(draft: GroupDraft, goals: List<GoalChoice>, onEvent: (GoalGroupsEvent) -> Unit) {
    AlertDialog(
        onDismissRequest = { onEvent(GoalGroupsEvent.Cancel) },
        title = {
            Text(stringResource(if (draft.uid.isEmpty()) R.string.goals_groups_new else R.string.goals_groups_edit))
        },
        text = {
            Column {
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { onEvent(GoalGroupsEvent.SetName(it)) },
                    label = { Text(stringResource(R.string.goals_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(R.string.goals_title),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
                if (goals.isEmpty()) Text(stringResource(R.string.goals_groups_add_first))
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(goals, key = GoalChoice::uid) { goal ->
                        val checked = goal.uid in draft.ruleUids
                        // One focus stop per row (REV-23): the row toggles, the checkbox only shows the state.
                        ListItem(
                            leadingContent = { Checkbox(checked = checked, onCheckedChange = null) },
                            content = { Text(goal.name) },
                            modifier = Modifier.toggleable(
                                value = checked,
                                role = Role.Checkbox,
                                onValueChange = { onEvent(GoalGroupsEvent.Toggle(goal.uid)) },
                            ),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onEvent(GoalGroupsEvent.Save) }, enabled = draft.canSave) {
                Text(stringResource(R.string.goals_save))
            }
        },
        dismissButton = {
            Row {
                if (draft.uid.isNotEmpty()) {
                    TextButton(onClick = { onEvent(GoalGroupsEvent.RequestDelete(draft.uid)) }) {
                        Text(stringResource(R.string.goals_delete))
                    }
                }
                TextButton(onClick = { onEvent(GoalGroupsEvent.Cancel) }) {
                    Text(stringResource(R.string.goals_cancel))
                }
            }
        },
    )
}

@Composable
private fun DeleteGroupDialog(groupName: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.goals_groups_delete_title, groupName)) },
        text = { Text(stringResource(R.string.goals_groups_delete_body)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.goals_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.goals_cancel)) } },
    )
}
