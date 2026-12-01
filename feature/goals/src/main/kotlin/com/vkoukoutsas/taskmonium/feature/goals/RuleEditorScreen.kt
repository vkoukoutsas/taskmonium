@file:Suppress("TooManyFunctions") // one composable per editor section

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.designsystem.component.SwitchListItem
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.Amounts
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.amountSuffix
import com.vkoukoutsas.taskmonium.core.model.shortDate
import com.vkoukoutsas.taskmonium.core.ui.AppIcon
import com.vkoukoutsas.taskmonium.core.ui.CategoryDot
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import com.vkoukoutsas.taskmonium.core.ui.formatDuration
import com.vkoukoutsas.taskmonium.core.ui.formatDurationForAccessibility
import com.vkoukoutsas.taskmonium.core.ui.label
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.TextStyle

@Composable
internal fun RuleEditorScreen(onClose: (message: String?) -> Unit, viewModel: RuleEditorViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // UX-31: saved, archived or deleted closes with a confirmation on the previous screen; ✕ closes quietly.
    LaunchedEffect(viewModel) { viewModel.closed.collect { message -> onClose(message) } }
    RuleEditorContent(uiState, viewModel::onEvent, onClose = { onClose(null) })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RuleEditorContent(
    uiState: RuleEditorUiState,
    onEvent: (RuleEditorEvent) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val editing = uiState as? RuleEditorUiState.Editing
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    // UX-13: closing (✕ or back) with unsaved edits asks first.
    val close: () -> Unit = {
        if (editing?.isDirty == true) {
            confirmDiscard = true
        } else {
            onClose()
        }
    }
    BackHandler(enabled = editing?.isDirty == true) { confirmDiscard = true }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(editorTitle(editing)) },
                navigationIcon = {
                    IconButton(onClick = close) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                },
                actions = {
                    if (editing != null) {
                        TextButton(onClick = { onEvent(RuleEditorEvent.Save) }) { Text("Save") }
                        if (!editing.isNew) EditorMenu(editing, onEvent, onDelete = { confirmDelete = true })
                    }
                },
            )
        },
    ) { padding ->
        when (uiState) {
            RuleEditorUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }

            RuleEditorUiState.NotFound -> EmptyState(
                icon = Icons.Outlined.Delete,
                title = "This rule no longer exists",
                body = "It was deleted.",
                modifier = Modifier.padding(padding),
            )

            is RuleEditorUiState.Editing -> EditorForm(uiState, onEvent, Modifier.padding(padding))
        }
    }
    if (confirmDelete) {
        DeleteDialog(
            custom = editing?.takeIf { it.domain == TrackingDomain.CUSTOM },
            onDelete = {
                confirmDelete = false
                onEvent(RuleEditorEvent.Delete)
            },
            onDismiss = { confirmDelete = false },
        )
    }
    if (confirmDiscard) {
        DiscardDialog(
            onDiscard = {
                confirmDiscard = false
                onClose()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
}

private fun editorTitle(editing: RuleEditorUiState.Editing?): String = when {
    editing?.isNew == false -> "Edit"
    editing?.domain == TrackingDomain.FITNESS -> "New fitness goal"
    editing?.domain == TrackingDomain.CUSTOM -> "New personal goal"
    else -> "New goal or limit"
}

@Composable
private fun DeleteDialog(custom: RuleEditorUiState.Editing?, onDelete: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (custom != null) "Delete this goal?" else "Delete this rule?") },
        text = { Text(custom?.let { deleteCustomText(it.entryCount) } ?: "Usage history is not affected.") },
        confirmButton = { TextButton(onClick = onDelete) { Text("Delete") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** UX-13: closing with unsaved edits. */
@Composable
private fun DiscardDialog(onDiscard: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Discard changes?") },
        text = { Text("Your edits will be lost.") },
        confirmButton = { TextButton(onClick = onDiscard) { Text("Discard") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Keep editing") } },
    )
}

/** UX-13: Archive (personal goals) and Delete live in the overflow menu, once each. */
@Composable
private fun EditorMenu(state: RuleEditorUiState.Editing, onEvent: (RuleEditorEvent) -> Unit, onDelete: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More options") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (state.domain == TrackingDomain.CUSTOM && !state.isArchived) {
                // CUS-10: hides the goal and keeps what was logged; restore it from Goals ⋮ Archived goals.
                DropdownMenuItem(
                    text = { Text("Archive") },
                    leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                    onClick = {
                        open = false
                        onEvent(RuleEditorEvent.Archive)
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

/** D8: names what a delete removes and points to Archive (⋮), which keeps it. */
internal fun deleteCustomText(entries: Int): String = when (entries) {
    0 -> "Nothing has been logged for it yet."
    1 -> "This also deletes the 1 entry you logged. Archive instead keeps it."
    else -> "This also deletes the $entries entries you logged. Archive instead keeps them."
}

@Composable
private fun EditorForm(state: RuleEditorUiState.Editing, onEvent: (RuleEditorEvent) -> Unit, modifier: Modifier) {
    val form = state.form
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        state.draftLabel?.let { name ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(
                    "Its category \"$name\" was deleted, so this rule is paused. Pick a new target to use it again.",
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        val custom = state.domain == TrackingDomain.CUSTOM
        when (state.domain) {
            TrackingDomain.FITNESS -> FitnessTargetSection(state, onEvent)

            TrackingDomain.CUSTOM -> CustomGoalSection(state, onEvent)

            TrackingDomain.SCREEN_TIME -> {
                TargetSection(state, onEvent)
                TypeSection(form.type, onEvent)
            }
        }
        PeriodSection(
            form.period,
            state.showProblems && RuleProblem.INVALID_DATES in state.problems,
            onEvent,
            allowOnce = custom,
        )
        AmountSection(form, onEvent)
        if (form.period == RulePeriod.Daily) {
            DaysSection(form.days, state.showProblems && RuleProblem.NO_ACTIVE_DAYS in state.problems, onEvent)
        }
        if (custom) ReminderSection(form, onEvent)
        SwitchListItem(
            title = "On",
            supportingText = if (custom) {
                "Paused goals are kept but not shown as due"
            } else {
                "Paused rules are kept but not evaluated"
            },
            checked = form.enabled,
            onCheckedChange = { onEvent(RuleEditorEvent.SetEnabled(it)) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TargetSection(state: RuleEditorUiState.Editing, onEvent: (RuleEditorEvent) -> Unit) {
    var pickApp by rememberSaveable { mutableStateOf(false) }
    val missingTarget = state.showProblems && RuleProblem.NO_TARGET in state.problems
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("For", inset = false)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                TargetKind.APP to "An app",
                TargetKind.CATEGORY to "A category",
                TargetKind.TOTAL to "All screen time",
            )
                .forEach { (kind, label) ->
                    FilterChip(
                        selected = state.kind == kind,
                        onClick = { onEvent(RuleEditorEvent.SelectKind(kind)) },
                        label = { Text(label) },
                    )
                }
        }
        when (state.kind) {
            TargetKind.APP -> {
                val target = state.form.target as? RuleTarget.App
                ListItem(
                    leadingContent = { target?.let { AppIcon(it.packageName) } },
                    content = { Text(state.target?.name ?: "Choose an app") },
                    supportingContent = { Text(if (target == null) "Tap to choose" else "Tap to change") },
                    modifier = Modifier.clickable { pickApp = true },
                )
            }

            TargetKind.CATEGORY -> CategoryChoices(state.categories, state.form.target, onEvent)

            TargetKind.TOTAL -> Text(
                "Every app that counts in your screen time (hidden apps don't).",
                style = MaterialTheme.typography.bodyMedium,
            )

            null -> Unit
        }
        if (missingTarget) Text("Choose what this rule is for", color = MaterialTheme.colorScheme.error)
    }
    if (pickApp) {
        AppPickerSheet(
            apps = state.apps,
            onPick = {
                onEvent(RuleEditorEvent.SelectApp(it))
                pickApp = false
            },
            onDismiss = { pickApp = false },
        )
    }
}

@Composable
private fun CategoryChoices(categories: List<Category>, target: RuleTarget?, onEvent: (RuleEditorEvent) -> Unit) {
    if (categories.isEmpty()) {
        Text(
            "No categories yet. Create one under Screen time → Categories.",
            style = MaterialTheme.typography.bodyMedium,
        )
        return
    }
    Column {
        categories.forEach { category ->
            val selected = target == RuleTarget.CategoryTarget(category.id)
            ListItem(
                leadingContent = { CategoryDot(category.colorArgb, size = 16.dp) },
                content = { Text(category.name) },
                trailingContent = { RadioButton(selected = selected, onClick = null) },
                modifier = Modifier.selectable(
                    selected = selected,
                    role = Role.RadioButton,
                    onClick = { onEvent(RuleEditorEvent.SelectCategory(category.id)) },
                ),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TypeSection(type: RuleType, onEvent: (RuleEditorEvent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("Type", inset = false)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(RuleType.MIN_GOAL, RuleType.LIMIT, RuleType.MAX_GOAL).forEach { option ->
                FilterChip(
                    selected = type == option,
                    onClick = { onEvent(RuleEditorEvent.SetType(option)) },
                    label = { Text(option.label) },
                )
            }
        }
        Text(
            when (type) {
                RuleType.MIN_GOAL -> "A goal: use it at least this much, e.g. for learning. Reached at 100 %."
                RuleType.LIMIT -> "A limit: use it at most this much. Turns amber at 80 % and red when reached."
                RuleType.MAX_GOAL -> "A softer cap: try to stay under it. Shown as progress only."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AmountSection(form: RuleForm, onEvent: (RuleEditorEvent) -> Unit) {
    val metric = form.metric
    val amount = form.amount
    val period = form.period
    val step = AmountPresets.step(metric, amount)
    val max = metric.maxPerDay * period.maxDays
    val group = (form.target as? RuleTarget.Fitness)?.group
    val custom = form.custom
    fun text(value: Int) = custom?.let { Amounts.custom(value.toLong(), it) }
        ?: Amounts.format(metric, value * metric.baseUnitsPerAmount, group)
    val per = when (period) {
        RulePeriod.Daily -> "per day"
        RulePeriod.Weekly -> "per week"
        RulePeriod.Monthly -> "per month"
        is RulePeriod.Custom -> "in total for these dates"
        is RulePeriod.Once -> "in total"
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
            when {
                custom?.kind == CustomKind.CHECK -> "How often, $per"
                form.type == RuleType.MIN_GOAL -> "At least, $per"
                else -> "At most, $per"
            },
            inset = false,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            FilledTonalIconButton(
                onClick = { onEvent(RuleEditorEvent.SetAmount(amount - step)) },
                enabled = amount > metric.minPerDay,
            ) { Icon(Icons.Filled.Remove, contentDescription = "Less") }
            Text(text(amount), style = MaterialTheme.typography.headlineMedium)
            FilledTonalIconButton(
                onClick = { onEvent(RuleEditorEvent.SetAmount(amount + step)) },
                enabled = amount < max,
            ) { Icon(Icons.Filled.Add, contentDescription = "More") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AmountPresets.presets(metric, period).filter { it <= max }.forEach { preset ->
                FilterChip(
                    selected = amount == preset,
                    onClick = { onEvent(RuleEditorEvent.SetAmount(preset)) },
                    label = { Text(text(preset)) },
                )
            }
        }
        Text(
            (if (metric.isTime) formatDurationForAccessibility(amount * MINUTE_MS) else text(amount)) + " " +
                period.amountSuffix(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DaysSection(days: Set<DayOfWeek>, showError: Boolean, onEvent: (RuleEditorEvent) -> Unit) {
    val locale = currentLocale()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("Days", inset = false)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DayOfWeek.entries.forEach { day ->
                FilterChip(
                    selected = day in days,
                    onClick = { onEvent(RuleEditorEvent.ToggleDay(day)) },
                    label = { Text(day.getDisplayName(TextStyle.SHORT, locale)) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { onEvent(RuleEditorEvent.SetDays(DayOfWeek.entries.toSet())) }) { Text("Every day") }
            TextButton(onClick = { onEvent(RuleEditorEvent.SetDays(DayOfWeek.entries.take(WORKDAYS).toSet())) }) {
                Text("Weekdays")
            }
            TextButton(onClick = { onEvent(RuleEditorEvent.SetDays(DayOfWeek.entries.drop(WORKDAYS).toSet())) }) {
                Text("Weekends")
            }
        }
        if (showError) Text("Choose at least one day", color = MaterialTheme.colorScheme.error)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppPickerSheet(apps: List<TrackedApp>, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = apps.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search apps") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        LazyColumn(Modifier.padding(bottom = 16.dp)) {
            items(shown, key = { it.packageName }) { app ->
                ListItem(
                    leadingContent = { AppIcon(app.packageName) },
                    content = { Text(app.label) },
                    supportingContent = { if (!app.isInstalled) Text("Not installed") },
                    modifier = Modifier.clickable { onPick(app.packageName) },
                )
            }
            if (shown.isEmpty()) {
                item {
                    ListItem(
                        leadingContent = { Icon(Icons.Outlined.Smartphone, contentDescription = null) },
                        content = { Text("No matching app") },
                        supportingContent = {
                            Text("Apps appear here once they were used. Hidden apps can't be chosen.")
                        },
                    )
                }
            }
        }
    }
}

private const val WORKDAYS = 5
private const val MINUTE_MS = 60_000L

@Preview
@Composable
private fun RuleEditorPreview() {
    TaskmoniumTheme {
        RuleEditorContent(
            uiState = RuleEditorUiState.Editing(
                form = RuleForm(RuleTarget.CategoryTarget(2), RuleType.MIN_GOAL, 120),
                isNew = true,
                domain = TrackingDomain.SCREEN_TIME,
                apps = emptyList(),
                categories = listOf(Category(1, "Social", 0xFF1E88E5), Category(2, "German learning", 0xFF43A047)),
                target = null,
                draftLabel = null,
                problems = emptySet(),
                showProblems = false,
                kind = TargetKind.CATEGORY,
            ),
            onEvent = {},
            onClose = {},
        )
    }
}
