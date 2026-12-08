@file:Suppress("TooManyFunctions") // one composable per editor section

package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.designsystem.component.SwitchListItem
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.Amounts
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.ui.AppIcon
import com.vkoukoutsas.taskmonium.core.ui.CategoryDot
import com.vkoukoutsas.taskmonium.core.ui.alerts
import com.vkoukoutsas.taskmonium.core.ui.amountSuffix
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import com.vkoukoutsas.taskmonium.core.ui.formatAmount
import com.vkoukoutsas.taskmonium.core.ui.formatDurationForAccessibility
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.format.TextStyle
import kotlin.math.roundToInt

@Composable
internal fun RuleEditorScreen(
    onClose: (message: String?) -> Unit,
    viewModel: RuleEditorViewModel = hiltViewModel(),
    historyViewModel: GoalHistoryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val history by historyViewModel.history.collectAsStateWithLifecycle()
    val badges by historyViewModel.badges.collectAsStateWithLifecycle()
    val res = LocalResources.current
    // UX-31: saved, archived or deleted closes with a confirmation on the previous screen; ✕ closes quietly.
    LaunchedEffect(viewModel, res) { viewModel.closed.collect { msgRes -> onClose(res.getString(msgRes)) } }
    RuleEditorContent(uiState, viewModel::onEvent, onClose = { onClose(null) }, history = history, badges = badges)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RuleEditorContent(
    uiState: RuleEditorUiState,
    onEvent: (RuleEditorEvent) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    history: GoalHistory? = null,
    badges: GoalBadges? = null,
) {
    val editing = uiState as? RuleEditorUiState.Editing
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var saveAttempts by remember { mutableIntStateOf(0) }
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
                title = { Text(stringResource(editorTitleRes(editing))) },
                navigationIcon = {
                    IconButton(onClick = close) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.goals_close))
                    }
                },
                actions = {
                    if (editing != null) {
                        TextButton(
                            onClick = {
                                onEvent(RuleEditorEvent.Save)
                                if (editing.problems.isNotEmpty()) saveAttempts++
                            },
                        ) { Text(stringResource(R.string.goals_save)) }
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
                title = stringResource(R.string.goals_not_found_title),
                body = stringResource(R.string.goals_not_found_body),
                modifier = Modifier.padding(padding),
            )

            is RuleEditorUiState.Editing -> EditorForm(
                uiState,
                onEvent,
                contentPadding = padding,
                history = history,
                badges = badges,
                saveAttempts = saveAttempts,
            )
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

private fun editorTitleRes(editing: RuleEditorUiState.Editing?): Int = when {
    editing?.isNew == false -> R.string.goals_editor_edit
    editing?.domain == TrackingDomain.FITNESS -> R.string.goals_editor_new_fitness
    editing?.domain == TrackingDomain.CUSTOM -> R.string.goals_editor_new_personal
    else -> R.string.goals_editor_new_screen_time
}

@Composable
private fun DeleteDialog(custom: RuleEditorUiState.Editing?, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val res = LocalResources.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.goals_delete_title)) },
        text = {
            Text(
                custom?.let { deleteCustomText(res, it.entryCount) }
                    ?: stringResource(R.string.goals_delete_usage_note),
            )
        },
        confirmButton = { TextButton(onClick = onDelete) { Text(stringResource(R.string.goals_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.goals_cancel)) } },
    )
}

/** UX-13: closing with unsaved edits. */
@Composable
private fun DiscardDialog(onDiscard: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.goals_discard_title)) },
        text = { Text(stringResource(R.string.goals_discard_body)) },
        confirmButton = { TextButton(onClick = onDiscard) { Text(stringResource(R.string.goals_discard)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.goals_keep_editing)) } },
    )
}

/** UX-13: Archive (personal goals) and Delete live in the overflow menu, once each. */
@Composable
private fun EditorMenu(state: RuleEditorUiState.Editing, onEvent: (RuleEditorEvent) -> Unit, onDelete: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.goals_more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (state.domain == TrackingDomain.CUSTOM && !state.isArchived) {
                // CUS-10: hides the goal and keeps what was logged; restore it from Goals ⋮ Archived goals.
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.goals_archive)) },
                    leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                    onClick = {
                        open = false
                        onEvent(RuleEditorEvent.Archive)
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

/** D8: names what a delete removes and points to Archive (⋮), which keeps it. */
internal fun deleteCustomText(res: Resources, entries: Int): String = when (entries) {
    0 -> res.getString(R.string.goals_delete_custom_zero)
    else -> res.getQuantityString(R.plurals.goals_delete_custom_entries, entries, entries)
}

@Composable
@Suppress("CyclomaticComplexMethod") // one branch per rule-kind field
private fun EditorForm(
    state: RuleEditorUiState.Editing,
    onEvent: (RuleEditorEvent) -> Unit,
    contentPadding: PaddingValues,
    history: GoalHistory?,
    badges: GoalBadges?,
    saveAttempts: Int = 0,
) {
    val form = state.form
    val scrollState = rememberScrollState()
    var viewportCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val sectionCoords = remember { mutableStateMapOf<RuleProblem, LayoutCoordinates>() }
    var handledSaveAttempt by remember { mutableIntStateOf(0) }
    val firstProblem = remember(state.problems) { PROBLEM_ORDER.firstOrNull { it in state.problems } }
    LaunchedEffect(saveAttempts, state.showProblems, firstProblem, sectionCoords[firstProblem]) {
        if (saveAttempts > handledSaveAttempt && state.showProblems && firstProblem != null) {
            val viewport = viewportCoords ?: return@LaunchedEffect
            val section = sectionCoords[firstProblem] ?: return@LaunchedEffect
            handledSaveAttempt = saveAttempts
            val y = (viewport.localPositionOf(section, Offset.Zero).y + scrollState.value)
                .roundToInt()
                .coerceAtLeast(0)
            scrollState.animateScrollTo(y)
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .consumeWindowInsets(contentPadding)
            .imePadding()
            .onGloballyPositioned { viewportCoords = it },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            state.draftLabel?.let { name ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text(
                        stringResource(R.string.goals_deleted_category_draft, name),
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            val custom = state.domain == TrackingDomain.CUSTOM
            val res = LocalResources.current
            // Direction C: one line naming every setting, also the folded ones.
            // No live region (REV-23): it would read the summary again on every keystroke.
            Text(editorSummary(res, form), style = MaterialTheme.typography.titleMedium)
            history?.let { GoalHistoryCard(it) }
            badges?.let { GoalBadgesCard(it) }
            when (state.domain) {
                TrackingDomain.FITNESS -> FitnessTargetSection(state, onEvent)

                TrackingDomain.CUSTOM -> CustomGoalSection(
                    state,
                    onEvent,
                    nameModifier = Modifier.trackProblem(RuleProblem.NO_NAME, sectionCoords),
                    unitModifier = Modifier.trackProblem(RuleProblem.INVALID_UNIT, sectionCoords),
                )

                TrackingDomain.SCREEN_TIME -> {
                    TargetSection(state, onEvent, Modifier.trackProblem(RuleProblem.NO_TARGET, sectionCoords))
                    AimSection(form.type, onEvent)
                }

                // Combined goals have their own editor (CMB-05).
                TrackingDomain.COMBINED -> Unit
            }
            Box(Modifier.trackProblem(RuleProblem.INVALID_DATES, sectionCoords)) {
                PeriodSection(
                    form.period,
                    state.showProblems && RuleProblem.INVALID_DATES in state.problems,
                    onEvent,
                    allowOnce = custom,
                )
            }
            RepeatSection(form.period, form.repeat, form.days, onEvent)
            AmountSection(
                form = form,
                amountInput = state.amountInput,
                showError = state.showProblems && RuleProblem.AMOUNT_OUT_OF_RANGE in state.problems,
                onEvent = onEvent,
                modifier = Modifier.trackProblem(RuleProblem.AMOUNT_OUT_OF_RANGE, sectionCoords),
            )
            MoreOptions(
                state = state,
                onEvent = onEvent,
                daysModifier = Modifier.trackProblem(RuleProblem.NO_ACTIVE_DAYS, sectionCoords),
                reminderModifier = Modifier.trackProblem(RuleProblem.INVALID_REMINDER, sectionCoords),
            )
        }
    }
}

/**
 * Direction C: days, a personal goal's aim, "+" step and reminder, and Paused. Open from the start when the goal uses
 * one of them ([usesMoreOptions]) or a problem inside needs fixing.
 */
@Composable
private fun MoreOptions(
    state: RuleEditorUiState.Editing,
    onEvent: (RuleEditorEvent) -> Unit,
    daysModifier: Modifier = Modifier,
    reminderModifier: Modifier = Modifier,
) {
    val form = state.form
    val daysError = state.showProblems && RuleProblem.NO_ACTIVE_DAYS in state.problems
    var open by rememberSaveable { mutableStateOf(usesMoreOptions(form)) }
    val expanded = open || daysError
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        ListItem(
            content = { Text(stringResource(R.string.goals_more_options)) },
            supportingContent = { if (!expanded) Text(stringResource(moreOptionsHintRes(state.domain))) },
            trailingContent = {
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                )
            },
            modifier = Modifier.clickable(
                onClickLabel = stringResource(
                    if (expanded) R.string.goals_hide_more_options else R.string.goals_show_more_options,
                ),
                onClick = { open = !expanded },
            ),
        )
        if (expanded) {
            if (state.domain == TrackingDomain.CUSTOM) CustomMoreOptions(form, onEvent)
            // CMB-07: a count of days counts the goal's days only (C4).
            if (form.period == RulePeriod.Daily || form.repeat?.unit == RepeatUnit.DAY) {
                Box(daysModifier) { DaysSection(form.days, daysError, onEvent) }
            }
            if (state.domain == TrackingDomain.CUSTOM) {
                Box(reminderModifier) { ReminderSection(form, onEvent) }
            }
            // UX-11: one word for the state, "Paused", as on the Goals tab.
            SwitchListItem(
                title = stringResource(R.string.goals_paused),
                supportingText = stringResource(R.string.goals_paused_summary),
                checked = !form.enabled,
                onCheckedChange = { onEvent(RuleEditorEvent.SetEnabled(!it)) },
            )
        }
    }
}

private fun moreOptionsHintRes(domain: TrackingDomain): Int = when (domain) {
    TrackingDomain.CUSTOM -> R.string.goals_more_hint_custom
    else -> R.string.goals_more_hint_default
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TargetSection(
    state: RuleEditorUiState.Editing,
    onEvent: (RuleEditorEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pickApp by rememberSaveable { mutableStateOf(false) }
    val missingTarget = state.showProblems && RuleProblem.NO_TARGET in state.problems
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.goals_section_for), inset = false)
        ChoiceRow(
            listOf(
                TargetKind.APP to stringResource(R.string.goals_target_app),
                TargetKind.CATEGORY to stringResource(R.string.goals_target_category),
                TargetKind.TOTAL to stringResource(R.string.goals_target_total),
            ),
            selected = state.kind,
            onSelect = { onEvent(RuleEditorEvent.SelectKind(it)) },
        )
        when (state.kind) {
            TargetKind.APP -> {
                val target = state.form.target as? RuleTarget.App
                ListItem(
                    leadingContent = { target?.let { AppIcon(it.packageName) } },
                    content = { Text(state.target?.name ?: stringResource(R.string.goals_choose_app)) },
                    supportingContent = {
                        Text(
                            stringResource(
                                if (target == null) R.string.goals_tap_to_choose else R.string.goals_tap_to_change,
                            ),
                        )
                    },
                    modifier = Modifier.clickable { pickApp = true },
                )
            }

            TargetKind.CATEGORY -> CategoryChoices(state.categories, state.form.target, onEvent)

            TargetKind.TOTAL -> Text(
                stringResource(R.string.goals_total_note),
                style = MaterialTheme.typography.bodyMedium,
            )

            null -> Unit
        }
        if (missingTarget) Text(stringResource(R.string.goals_error_no_target), color = MaterialTheme.colorScheme.error)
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
            stringResource(R.string.goals_no_categories),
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

/**
 * UX-11 (D-5): "At least" or "At most", and for "At most" whether to be alerted. The model keeps three types:
 * At least = MIN_GOAL, At most + alerts = LIMIT, At most without = MAX_GOAL.
 */
@Composable
private fun AimSection(type: RuleType, onEvent: (RuleEditorEvent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.goals_section_aim), inset = false)
        ChoiceRow(
            listOf(
                true to stringResource(R.string.goals_aim_at_least),
                false to stringResource(R.string.goals_aim_at_most),
            ),
            selected = type == RuleType.MIN_GOAL,
            onSelect = { atLeast ->
                when {
                    atLeast -> onEvent(RuleEditorEvent.SetType(RuleType.MIN_GOAL))
                    type == RuleType.MIN_GOAL -> onEvent(RuleEditorEvent.SetType(RuleType.LIMIT))
                    else -> Unit // already "At most": keep the alert setting
                }
            },
        )
        if (type != RuleType.MIN_GOAL) {
            SwitchListItem(
                title = stringResource(R.string.goals_alert_close),
                supportingText = stringResource(R.string.goals_alert_close_summary),
                checked = type.alerts,
                onCheckedChange = { onEvent(RuleEditorEvent.SetType(if (it) RuleType.LIMIT else RuleType.MAX_GOAL)) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AmountSection(
    form: RuleForm,
    amountInput: String,
    showError: Boolean,
    onEvent: (RuleEditorEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val res = LocalResources.current
    val locale = currentLocale()
    val metric = form.metric
    val amount = form.amount
    val period = form.amountPeriod // CMB-07: a repeat count's amount is for each day or week
    val step = AmountPresets.step(metric, amount)
    val max = metric.maxPerDay * period.maxDays
    val group = (form.target as? RuleTarget.Fitness)?.group
    val custom = form.custom
    fun text(value: Int) = if (custom != null) {
        formatAmount(res, UsageRule(0, custom, form.type, value), value.toLong())
    } else {
        formatAmount(res, metric, value * metric.baseUnitsPerAmount, group)
    }
    val per = perText(res, period)
    val parsedInput = amountInput.toIntOrNull()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
            res.getString(
                when {
                    custom?.kind == CustomKind.CHECK -> R.string.goals_amount_how_often
                    form.type == RuleType.MIN_GOAL -> R.string.goals_amount_at_least
                    else -> R.string.goals_amount_at_most
                },
                per,
            ),
            inset = false,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            FilledTonalIconButton(
                onClick = { onEvent(RuleEditorEvent.SetAmount(amount - step)) },
                enabled = amount > metric.minPerDay,
            ) { Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.goals_less)) }
            Text(text(amount), style = MaterialTheme.typography.headlineMedium)
            FilledTonalIconButton(
                onClick = { onEvent(RuleEditorEvent.SetAmount(amount + step)) },
                enabled = amount < max,
            ) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.goals_more)) }
        }
        OutlinedTextField(
            value = amountInput,
            onValueChange = { new ->
                onEvent(RuleEditorEvent.SetAmountInput(new.filter(Char::isDigit).take(MAX_AMOUNT_DIGITS)))
            },
            label = { Text(stringResource(amountInputLabelRes(metric, custom, group))) },
            suffix = amountInputSuffix(res, metric, custom, group)?.let { unit -> { Text(unit) } },
            singleLine = true,
            isError = showError,
            supportingText = if (showError) {
                { Text(amountRangeError(res, metric.minPerDay, max, locale)) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().bringIntoViewOnFocus(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AmountPresets.presets(metric, period).filter { it <= max }.forEach { preset ->
                FilterChip(
                    selected = amount == preset && parsedInput == preset,
                    onClick = { onEvent(RuleEditorEvent.SetAmount(preset)) },
                    label = { Text(text(preset)) },
                )
            }
        }
        Text(
            (if (metric.isTime) formatDurationForAccessibility(res, amount * MINUTE_MS) else text(amount)) + " " +
                period.amountSuffix(res),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun amountInputLabelRes(metric: RuleMetric, custom: RuleTarget.Custom?, group: ActivityGroup?): Int =
    when (metric) {
        RuleMetric.SCREEN_TIME, RuleMetric.ACTIVITY_MINUTES -> R.string.goals_label_minutes

        RuleMetric.STEPS -> R.string.goals_label_steps

        RuleMetric.ACTIVITY_SESSIONS -> when (group) {
            ActivityGroup.CYCLING -> R.string.goals_label_rides
            ActivityGroup.WALKING_HIKING -> R.string.goals_label_walks
            null -> R.string.goals_label_activities
        }

        RuleMetric.CUSTOM_COUNT ->
            if (custom?.kind == CustomKind.CHECK) R.string.goals_label_times else R.string.goals_label_amount

        RuleMetric.COMBINED -> R.string.goals_label_percent
    }

private fun amountInputSuffix(
    res: Resources,
    metric: RuleMetric,
    custom: RuleTarget.Custom?,
    group: ActivityGroup?,
): String? = when (metric) {
    RuleMetric.SCREEN_TIME, RuleMetric.ACTIVITY_MINUTES -> res.getString(R.string.goals_suffix_min)

    RuleMetric.STEPS -> res.getString(R.string.goals_suffix_steps)

    RuleMetric.ACTIVITY_SESSIONS -> res.getString(
        when (group) {
            ActivityGroup.CYCLING -> R.string.goals_suffix_rides
            ActivityGroup.WALKING_HIKING -> R.string.goals_suffix_walks
            null -> R.string.goals_suffix_activities
        },
    )

    RuleMetric.CUSTOM_COUNT -> if (custom?.kind == CustomKind.CHECK) {
        res.getString(R.string.goals_suffix_times)
    } else {
        custom?.unit?.trim()?.takeIf { it.isNotEmpty() }
    }

    RuleMetric.COMBINED -> "%"
}

private fun amountRangeError(res: Resources, min: Int, max: Int, locale: java.util.Locale): String = res.getString(
    R.string.goals_amount_range_error,
    Amounts.number(min.toLong(), locale),
    Amounts.number(max.toLong(), locale),
)

private fun Modifier.trackProblem(problem: RuleProblem, coords: MutableMap<RuleProblem, LayoutCoordinates>): Modifier =
    onGloballyPositioned { coords[problem] = it }

private val PROBLEM_ORDER = listOf(
    RuleProblem.NO_NAME,
    RuleProblem.INVALID_UNIT,
    RuleProblem.NO_TARGET,
    RuleProblem.INVALID_DATES,
    RuleProblem.AMOUNT_OUT_OF_RANGE,
    RuleProblem.NO_ACTIVE_DAYS,
    RuleProblem.INVALID_REMINDER,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DaysSection(days: Set<DayOfWeek>, showError: Boolean, onEvent: (RuleEditorEvent) -> Unit) {
    val locale = currentLocale()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(stringResource(R.string.goals_section_days), inset = false)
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
            TextButton(onClick = { onEvent(RuleEditorEvent.SetDays(DayOfWeek.entries.toSet())) }) {
                Text(stringResource(R.string.goals_every_day))
            }
            TextButton(onClick = { onEvent(RuleEditorEvent.SetDays(DayOfWeek.entries.take(WORKDAYS).toSet())) }) {
                Text(stringResource(R.string.goals_weekdays))
            }
            TextButton(onClick = { onEvent(RuleEditorEvent.SetDays(DayOfWeek.entries.drop(WORKDAYS).toSet())) }) {
                Text(stringResource(R.string.goals_weekends))
            }
        }
        if (showError) Text(stringResource(R.string.goals_error_no_days), color = MaterialTheme.colorScheme.error)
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
            label = { Text(stringResource(R.string.goals_search_apps)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        LazyColumn(Modifier.padding(bottom = 16.dp)) {
            items(shown, key = { it.packageName }) { app ->
                ListItem(
                    leadingContent = { AppIcon(app.packageName) },
                    content = { Text(app.label) },
                    supportingContent = { if (!app.isInstalled) Text(stringResource(R.string.goals_not_installed)) },
                    modifier = Modifier.clickable { onPick(app.packageName) },
                )
            }
            if (shown.isEmpty()) {
                item {
                    ListItem(
                        leadingContent = { Icon(Icons.Outlined.Smartphone, contentDescription = null) },
                        content = { Text(stringResource(R.string.goals_no_matching_app)) },
                        supportingContent = { Text(stringResource(R.string.goals_no_matching_app_hint)) },
                    )
                }
            }
        }
    }
}

/**
 * CMB-08: keeps a focused field (including its label and supporting text) scrolled above the soft keyboard both
 * when focus arrives and as the IME inset changes.
 */
@Composable
internal fun Modifier.bringIntoViewOnFocus(): Modifier {
    val requester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    LaunchedEffect(focused, ime, density) {
        if (!focused) return@LaunchedEffect
        snapshotFlow { ime.getBottom(density) }
            .distinctUntilChanged()
            .collectLatest {
                withFrameNanos {}
                requester.bringIntoView()
            }
    }
    return bringIntoViewRequester(requester).onFocusChanged { state ->
        focused = state.isFocused
        if (state.isFocused) scope.launch { requester.bringIntoView() }
    }
}

private const val WORKDAYS = 5
private const val MINUTE_MS = 60_000L
private const val MAX_AMOUNT_DIGITS = 8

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

/** What the amount is for: "per day", "per year", "in total"… */
private fun perText(res: Resources, period: RulePeriod): String = res.getString(
    when (period) {
        RulePeriod.Daily -> R.string.goals_per_day
        RulePeriod.Weekly -> R.string.goals_per_week
        RulePeriod.Monthly -> R.string.goals_per_month
        RulePeriod.Yearly -> R.string.goals_per_year
        is RulePeriod.Custom -> R.string.goals_per_dates
        is RulePeriod.Once -> R.string.goals_per_total
    },
)
