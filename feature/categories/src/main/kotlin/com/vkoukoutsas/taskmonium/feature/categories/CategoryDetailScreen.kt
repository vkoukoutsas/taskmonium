package com.vkoukoutsas.taskmonium.feature.categories

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.ui.AppIcon
import com.vkoukoutsas.taskmonium.core.ui.CategoryDot
import com.vkoukoutsas.taskmonium.core.ui.CategoryEditDialog
import com.vkoukoutsas.taskmonium.core.ui.EditorMessageEffect
import com.vkoukoutsas.taskmonium.core.ui.alerts
import com.vkoukoutsas.taskmonium.core.ui.formatDurationText
import com.vkoukoutsas.taskmonium.core.ui.periodTitle
import com.vkoukoutsas.taskmonium.core.ui.ruleAmountText
import java.time.LocalDate

@Composable
internal fun CategoryDetailScreen(
    onBack: () -> Unit,
    onAppClick: (packageName: String, kind: PeriodKind, anchor: LocalDate) -> Unit,
    onAddRule: (categoryId: Long) -> Unit = {},
    onEditRule: (ruleId: Long) -> Unit = {},
    editorMessages: SavedStateHandle? = null,
    viewModel: CategoryDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val res = LocalResources.current
    EditorMessageEffect(editorMessages, snackbar)
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val text = when (val change = message.change) {
                is CategoryDetailMessage.Change.Removed ->
                    res.getString(R.string.categories_removed_from, change.appLabel, change.categoryName)

                is CategoryDetailMessage.Change.Added ->
                    res.getQuantityString(
                        R.plurals.categories_added_to,
                        change.count,
                        change.count,
                        change.categoryName,
                    )
            }
            val undo = res.getString(R.string.categories_undo)
            val result = snackbar.showSnackbar(text, actionLabel = undo, withDismissAction = true)
            if (result == SnackbarResult.ActionPerformed) viewModel.onEvent(message.undo)
        }
    }
    LaunchedEffect(uiState) { if (uiState == CategoryDetailUiState.Deleted) onBack() }
    CategoryDetailContent(
        uiState,
        viewModel::onEvent,
        onBack,
        onAppClick,
        snackbar = snackbar,
        onAddRule = onAddRule,
        onEditRule = onEditRule,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategoryDetailContent(
    uiState: CategoryDetailUiState,
    onEvent: (CategoryDetailEvent) -> Unit,
    onBack: () -> Unit,
    onAppClick: (String, PeriodKind, LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    onAddRule: (Long) -> Unit = {},
    onEditRule: (Long) -> Unit = {},
) {
    val state = uiState as? CategoryDetailUiState.Success
    val category = state?.category
    var dialog by rememberSaveable { mutableStateOf(DetailDialog.NONE) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(category?.name ?: stringResource(R.string.categories_uncategorized)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.categories_back),
                        )
                    }
                },
                actions = {
                    if (category != null) {
                        IconButton(onClick = { dialog = DetailDialog.EDIT }) {
                            Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.categories_edit))
                        }
                        IconButton(onClick = { dialog = DetailDialog.DELETE }) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.categories_delete))
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (category != null) {
                ExtendedFloatingActionButton(
                    onClick = { dialog = DetailDialog.ADD },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.categories_add_apps)) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (state == null) {
            Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
        } else {
            MemberList(
                state = state,
                onEvent = onEvent,
                onAppClick = onAppClick,
                onAddRule = { category?.let { onAddRule(it.id) } },
                onEditRule = onEditRule,
                modifier = Modifier.padding(padding),
            )
        }
    }
    if (state != null && category != null) {
        when (dialog) {
            DetailDialog.EDIT -> CategoryEditDialog(
                initial = category,
                takenNames = state.categories.mapTo(HashSet()) { it.name },
                onSave = { name, color ->
                    onEvent(CategoryDetailEvent.Edit(name, color))
                    dialog = DetailDialog.NONE
                },
                onDismiss = { dialog = DetailDialog.NONE },
            )

            DetailDialog.DELETE -> DeleteDialog(
                category = category,
                appCount = state.members.size,
                rules = state.rules,
                onConfirm = { deleteRules ->
                    onEvent(CategoryDetailEvent.Delete(deleteRules))
                    dialog = DetailDialog.NONE
                },
                onDismiss = { dialog = DetailDialog.NONE },
            )

            DetailDialog.ADD -> AddAppsSheet(
                categoryName = category.name,
                candidates = state.candidates,
                onAdd = {
                    onEvent(CategoryDetailEvent.AddApps(it))
                    dialog = DetailDialog.NONE
                },
                onDismiss = { dialog = DetailDialog.NONE },
            )

            DetailDialog.NONE -> Unit
        }
    }
}

private enum class DetailDialog { NONE, EDIT, DELETE, ADD }

@Composable
private fun MemberList(
    state: CategoryDetailUiState.Success,
    onEvent: (CategoryDetailEvent) -> Unit,
    onAppClick: (String, PeriodKind, LocalDate) -> Unit,
    onAddRule: () -> Unit,
    onEditRule: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val anchor = state.period.anchor(state.today)
    LazyColumn(modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CategoryDot(state.category?.colorArgb, size = 16.dp)
                    Text(
                        periodTitle(LocalResources.current, state.period, state.today),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Text(formatDurationText(state.totalMillis), style = MaterialTheme.typography.headlineMedium)
            }
        }
        if (state.category != null) {
            // Goals and limits for the whole group, e.g. "German learning: at least 2 h a day".
            items(state.rules, key = { "rule-${it.id}" }) { rule ->
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.Flag, contentDescription = null) },
                    content = { Text(ruleAmountText(rule)) },
                    supportingContent = {
                        Text(
                            listOfNotNull(
                                stringResource(R.string.categories_alerts).takeIf { rule.type.alerts },
                                stringResource(R.string.categories_paused).takeUnless { rule.enabled },
                            ).joinToString(" · "),
                        )
                    },
                    modifier = Modifier.animateItem().clickable { onEditRule(rule.id) },
                )
            }
            item {
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.Flag, contentDescription = null) },
                    content = { Text(stringResource(R.string.categories_add_goal)) },
                    modifier = Modifier.clickable(onClick = onAddRule),
                )
                HorizontalDivider()
            }
        }
        if (state.members.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Filled.Add,
                    title = if (state.category == null) {
                        stringResource(R.string.categories_all_have_category)
                    } else {
                        stringResource(R.string.categories_no_apps)
                    },
                    body = if (state.category == null) {
                        stringResource(R.string.categories_uncategorized_hint)
                    } else {
                        stringResource(R.string.categories_empty_hint)
                    },
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
        items(state.members, key = { it.app.packageName }) { usage ->
            MemberRow(
                usage = usage,
                modifier = Modifier.animateItem(),
                canRemove = state.category != null,
                onClick = { onAppClick(usage.app.packageName, state.period.kind, anchor) },
                onRemove = { onEvent(CategoryDetailEvent.Remove(usage.app)) },
            )
        }
        if (state.category == null) {
            item {
                Text(
                    stringResource(R.string.categories_give_category_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        item { Box(Modifier.padding(bottom = 96.dp)) }
    }
}

@Composable
private fun MemberRow(
    usage: AppUsage,
    canRemove: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    ListItem(
        modifier = modifier.clickable(onClick = onClick),
        leadingContent = { AppIcon(usage.app.packageName) },
        content = { Text(usage.app.label) },
        supportingContent = { Text(formatDurationText(usage.foregroundMillis)) },
        trailingContent = {
            if (canRemove) {
                IconButton(onClick = onRemove) {
                    Icon(
                        Icons.Outlined.RemoveCircleOutline,
                        contentDescription = stringResource(R.string.categories_remove_app, usage.app.label),
                    )
                }
            }
        },
    )
}

@Composable
private fun DeleteDialog(
    category: Category,
    appCount: Int,
    rules: List<UsageRule>,
    onConfirm: (deleteRules: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val res = LocalResources.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.categories_delete_title, category.name)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(res.getQuantityString(R.plurals.categories_delete_apps, appCount, appCount))
                if (rules.isNotEmpty()) {
                    // CAT-07: the user sees which goals and limits are affected and chooses what happens to them.
                    Text(res.getQuantityString(R.plurals.categories_goals_use, rules.size, rules.size))
                    rules.forEach { rule -> Text("• ${ruleAmountText(rule)}") }
                    Text(
                        stringResource(R.string.categories_pause_or_delete),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            if (rules.isEmpty()) {
                TextButton(onClick = { onConfirm(false) }) { Text(stringResource(R.string.categories_delete_button)) }
            } else {
                Row {
                    TextButton(onClick = { onConfirm(true) }) { Text(stringResource(R.string.categories_delete_goals)) }
                    TextButton(onClick = { onConfirm(false) }) { Text(stringResource(R.string.categories_pause_goals)) }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.categories_cancel)) } },
    )
}

/** CAT-03: multi-select. Apps from another category move here (shown as "In Social"). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddAppsSheet(
    categoryName: String,
    candidates: List<AppCandidate>,
    onAdd: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable(
        stateSaver = listSaver(save = { it.toList() }, restore = { it.toSet() }),
    ) { mutableStateOf<Set<String>>(emptySet()) }
    val shown = candidates.filter { query.isBlank() || it.app.label.contains(query.trim(), ignoreCase = true) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.categories_add_apps_to, categoryName),
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.categories_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { onAdd(selected) }, enabled = selected.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (selected.isEmpty()) {
                        stringResource(R.string.categories_add)
                    } else {
                        stringResource(R.string.categories_add_count, selected.size)
                    },
                )
            }
        }
        LazyColumn(Modifier.padding(bottom = 16.dp)) {
            items(shown, key = { it.app.packageName }) { candidate ->
                val pkg = candidate.app.packageName
                val checked = pkg in selected
                // One focus stop and one announcement per row: the row toggles, the Checkbox is display-only.
                ListItem(
                    modifier = Modifier.toggleable(
                        value = checked,
                        role = Role.Checkbox,
                        onValueChange = { selected = if (it) selected + pkg else selected - pkg },
                    ),
                    leadingContent = { AppIcon(pkg) },
                    content = { Text(candidate.app.label) },
                    supportingContent = candidate.currentCategory?.let { current ->
                        { Text(stringResource(R.string.categories_in, current.name)) }
                    },
                    trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
                )
            }
        }
    }
}

@Preview
@Composable
private fun CategoryDetailPreview() {
    val today = LocalDate.of(2026, 11, 30)
    val learning = Category(2, "German learning", 0xFF43A047)
    TaskmoniumTheme {
        CategoryDetailContent(
            uiState = CategoryDetailUiState.Success(
                category = learning,
                period = UsagePeriod.Day(today),
                today = today,
                members = listOf(
                    AppUsage(TrackedApp("com.duolingo", "Duolingo", categoryId = 2), 25 * 60_000, 2, 0),
                    AppUsage(TrackedApp("com.babbel", "Babbel", categoryId = 2), 0, 0, 0),
                ),
                candidates = emptyList(),
                categories = listOf(learning),
            ),
            onEvent = {},
            onBack = {},
            onAppClick = { _, _, _ -> },
        )
    }
}
