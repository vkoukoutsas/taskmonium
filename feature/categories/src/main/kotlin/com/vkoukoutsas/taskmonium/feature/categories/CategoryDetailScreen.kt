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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.vkoukoutsas.taskmonium.core.model.title
import com.vkoukoutsas.taskmonium.core.ui.AppIcon
import com.vkoukoutsas.taskmonium.core.ui.CategoryDot
import com.vkoukoutsas.taskmonium.core.ui.CategoryEditDialog
import com.vkoukoutsas.taskmonium.core.ui.EditorMessageEffect
import com.vkoukoutsas.taskmonium.core.ui.alerts
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import com.vkoukoutsas.taskmonium.core.ui.formatDurationText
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
    EditorMessageEffect(editorMessages, snackbar)
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val result = snackbar.showSnackbar(message.text, actionLabel = "Undo", withDismissAction = true)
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
                title = { Text(category?.name ?: "Uncategorized") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (category != null) {
                        IconButton(onClick = { dialog = DetailDialog.EDIT }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit category")
                        }
                        IconButton(onClick = { dialog = DetailDialog.DELETE }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Delete category")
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
                    text = { Text("Add apps") },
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
                        state.period.title(state.today, currentLocale()),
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
                                if (rule.type.alerts) "Alerts" else null,
                                "Paused".takeUnless {
                                    rule.enabled
                                },
                            ).joinToString(" · "),
                        )
                    },
                    modifier = Modifier.animateItem().clickable { onEditRule(rule.id) },
                )
            }
            item {
                ListItem(
                    leadingContent = { Icon(Icons.Outlined.Flag, contentDescription = null) },
                    content = { Text("Add a goal for this category") },
                    modifier = Modifier.clickable(onClick = onAddRule),
                )
                HorizontalDivider()
            }
        }
        if (state.members.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Filled.Add,
                    title = if (state.category == null) "Every used app has a category" else "No apps yet",
                    body = if (state.category == null) {
                        "Apps without a category that were used in this period appear here."
                    } else {
                        "Add apps to see their time together and to set goals for the whole group."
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
                    "Open an app to give it a category, or add apps from a category.",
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
                    Icon(Icons.Outlined.RemoveCircleOutline, contentDescription = "Remove ${usage.app.label}")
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
    val apps = if (appCount == 1) "Its app becomes" else "Its $appCount apps become"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete ${category.name}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$apps Uncategorized. Usage history is kept.")
                if (rules.isNotEmpty()) {
                    // CAT-07: the user sees which goals and limits are affected and chooses what happens to them.
                    Text(
                        if (rules.size == 1) {
                            "1 goal uses this category:"
                        } else {
                            "${rules.size} goals use this category:"
                        },
                    )
                    rules.forEach { rule -> Text("• ${ruleAmountText(rule)}") }
                    Text(
                        "Pause keeps them so you can choose another category later. Delete removes them.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            if (rules.isEmpty()) {
                TextButton(onClick = { onConfirm(false) }) { Text("Delete") }
            } else {
                Row {
                    TextButton(onClick = { onConfirm(true) }) { Text("Delete goals") }
                    TextButton(onClick = { onConfirm(false) }) { Text("Pause goals") }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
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
    var selected by remember { mutableStateOf(setOf<String>()) }
    val shown = candidates.filter { query.isBlank() || it.app.label.contains(query.trim(), ignoreCase = true) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Add apps to $categoryName", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { onAdd(selected) }, enabled = selected.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text(if (selected.isEmpty()) "Add" else "Add ${selected.size}")
            }
        }
        LazyColumn(Modifier.padding(bottom = 16.dp)) {
            items(shown, key = { it.app.packageName }) { candidate ->
                val pkg = candidate.app.packageName
                val checked = pkg in selected
                val toggle = { selected = if (checked) selected - pkg else selected + pkg }
                ListItem(
                    modifier = Modifier.clickable(role = Role.Checkbox, onClick = toggle),
                    leadingContent = { AppIcon(pkg) },
                    content = { Text(candidate.app.label) },
                    supportingContent = candidate.currentCategory?.let { { Text("In ${it.name}") } },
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
