@file:Suppress("TooManyFunctions") // one small composable per section

package com.vkoukoutsas.taskmonium.feature.appdetail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.BucketSize
import com.vkoukoutsas.taskmonium.core.model.BucketTotal
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.PeriodStats
import com.vkoukoutsas.taskmonium.core.model.PeriodUsage
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.TrackingMode
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.ui.AppIcon
import com.vkoukoutsas.taskmonium.core.ui.CategoryDot
import com.vkoukoutsas.taskmonium.core.ui.CategoryEditDialog
import com.vkoukoutsas.taskmonium.core.ui.CategoryPickerSheet
import com.vkoukoutsas.taskmonium.core.ui.EditorMessageEffect
import com.vkoukoutsas.taskmonium.core.ui.PeriodChart
import com.vkoukoutsas.taskmonium.core.ui.PeriodNavigator
import com.vkoukoutsas.taskmonium.core.ui.PeriodPickerDialog
import com.vkoukoutsas.taskmonium.core.ui.PeriodSelector
import com.vkoukoutsas.taskmonium.core.ui.PeriodStatsSummary
import com.vkoukoutsas.taskmonium.core.ui.RuleProgressRow
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import com.vkoukoutsas.taskmonium.core.ui.formatDuration
import com.vkoukoutsas.taskmonium.core.ui.formatDurationText
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun AppDetailScreen(
    onBack: () -> Unit,
    onAddRule: (packageName: String) -> Unit,
    onEditRule: (ruleId: Long) -> Unit,
    onCategoryClick: (categoryId: Long, kind: PeriodKind, anchor: LocalDate) -> Unit = { _, _, _ -> },
    editorMessages: SavedStateHandle? = null,
    viewModel: AppDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val trackingMode by viewModel.trackingMode.collectAsStateWithLifecycle()
    val stopTracking by viewModel.stopTracking.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val stopFailedText = stringResource(R.string.appdetail_stop_failed)
    // DNT-03: once converted there is no detail left to show here.
    LaunchedEffect(stopTracking) {
        when (stopTracking) {
            StopTrackingState.DONE -> onBack()

            StopTrackingState.FAILED -> {
                snackbarHostState.showSnackbar(stopFailedText)
                viewModel.onStopFailureShown()
            }

            else -> Unit
        }
    }
    EditorMessageEffect(editorMessages, snackbarHostState)
    LifecycleResumeEffect(Unit) {
        viewModel.onEvent(AppDetailEvent.Resumed)
        onPauseOrDispose { }
    }
    AppDetailContent(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onBack = onBack,
        onAddRule = onAddRule,
        onEditRule = onEditRule,
        onCategoryClick = onCategoryClick,
        snackbarHostState = snackbarHostState,
        trackingMode = trackingMode,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppDetailContent(
    uiState: AppDetailUiState,
    onEvent: (AppDetailEvent) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onAddRule: (String) -> Unit = {},
    onEditRule: (Long) -> Unit = {},
    onCategoryClick: (categoryId: Long, kind: PeriodKind, anchor: LocalDate) -> Unit = { _, _, _ -> },
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    trackingMode: TrackingMode? = null,
) {
    var showStop by rememberSaveable { mutableStateOf(false) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var categoryDialog by rememberSaveable { mutableStateOf(CategoryDialog.NONE) }
    val scope = rememberCoroutineScope()
    val res = LocalResources.current
    val success = uiState as? AppDetailUiState.Success
    // UX-06: hiding changes totals everywhere, so it can be undone right away.
    val setHidden: (Boolean) -> Unit = { hidden ->
        onEvent(AppDetailEvent.SetHidden(hidden))
        if (hidden && success != null) {
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                val result = snackbarHostState.showSnackbar(
                    res.getString(R.string.appdetail_hidden_snackbar, success.app.label),
                    actionLabel = res.getString(R.string.appdetail_undo),
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed) onEvent(AppDetailEvent.SetHidden(false))
            }
        }
    }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(success?.app?.label.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.appdetail_back),
                        )
                    }
                },
                actions = {
                    if (success != null) {
                        AppMenu(
                            hidden = success.app.isExcluded,
                            onChangeCategory = { categoryDialog = CategoryDialog.PICK },
                            onSetHidden = setHidden,
                            notTracked =
                            trackingMode == TrackingMode.DAILY_TOTALS || trackingMode == TrackingMode.EXCLUDE,
                            onStopTracking = { showStop = true },
                            onTrackAgain = { onEvent(AppDetailEvent.TrackAgain) },
                        )
                    }
                },
            )
        },
    ) { padding ->
        when (uiState) {
            AppDetailUiState.Loading -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            is AppDetailUiState.Success -> {
                DetailList(
                    state = uiState,
                    onEvent = onEvent,
                    onPickPeriod = { showPicker = true },
                    onAddRule = { onAddRule(uiState.app.packageName) },
                    onEditRule = onEditRule,
                    onCategoryClick = {
                        onCategoryClick(it, uiState.period.kind, uiState.period.anchor(uiState.today))
                    },
                    modifier = Modifier.padding(padding),
                )
                CategoryDialogs(uiState, categoryDialog, onEvent, onChange = { categoryDialog = it })
                if (showStop) {
                    StopTrackingDialog(
                        appLabel = uiState.app.label,
                        onConfirm = {
                            showStop = false
                            onEvent(AppDetailEvent.StopTracking(keepTotals = it))
                        },
                        onDismiss = { showStop = false },
                    )
                }
                if (showPicker) {
                    PeriodPickerDialog(
                        period = uiState.period,
                        today = uiState.today,
                        firstRecordedDay = uiState.usage.firstRecordedDay,
                        onSelect = {
                            onEvent(AppDetailEvent.SelectPeriod(it))
                            showPicker = false
                        },
                        onDismiss = { showPicker = false },
                    )
                }
            }
        }
    }
}

private enum class CategoryDialog { NONE, PICK, CREATE }

/** UX-06: the settings of this app sit in the overflow, so the screen itself shows data. */
@Composable
@Suppress("LongParameterList") // one callback per menu item
private fun AppMenu(
    hidden: Boolean,
    onChangeCategory: () -> Unit,
    onSetHidden: (Boolean) -> Unit,
    notTracked: Boolean = false,
    onStopTracking: () -> Unit = {},
    onTrackAgain: () -> Unit = {},
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.appdetail_more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.appdetail_change_category)) },
                onClick = {
                    open = false
                    onChangeCategory()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(if (hidden) R.string.appdetail_show else R.string.appdetail_hide)) },
                onClick = {
                    open = false
                    onSetHidden(!hidden)
                },
            )
            // DNT-03 / DNT-07: unlike Hide, this deletes stored detail (a confirmation dialog follows).
            DropdownMenuItem(
                text = {
                    val label = if (notTracked) R.string.appdetail_track_again else R.string.appdetail_stop_tracking
                    Text(stringResource(label))
                },
                onClick = {
                    open = false
                    if (notTracked) onTrackAgain() else onStopTracking()
                },
            )
        }
    }
}

/** DET-03: pick a category for this app, or create one and put the app in it. */
@Composable
private fun CategoryDialogs(
    state: AppDetailUiState.Success,
    dialog: CategoryDialog,
    onEvent: (AppDetailEvent) -> Unit,
    onChange: (CategoryDialog) -> Unit,
) {
    when (dialog) {
        CategoryDialog.PICK -> CategoryPickerSheet(
            categories = state.categories,
            selectedId = state.category?.id,
            onSelect = {
                onEvent(AppDetailEvent.SetCategory(it))
                onChange(CategoryDialog.NONE)
            },
            onCreateNew = { onChange(CategoryDialog.CREATE) },
            onDismiss = { onChange(CategoryDialog.NONE) },
        )

        CategoryDialog.CREATE -> CategoryEditDialog(
            initial = null,
            takenNames = state.categories.mapTo(HashSet()) { it.name },
            onSave = { name, color ->
                onEvent(AppDetailEvent.CreateCategory(name, color))
                onChange(CategoryDialog.NONE)
            },
            onDismiss = { onChange(CategoryDialog.NONE) },
        )

        CategoryDialog.NONE -> Unit
    }
}

@Composable
private fun DetailList(
    state: AppDetailUiState.Success,
    onEvent: (AppDetailEvent) -> Unit,
    onPickPeriod: () -> Unit,
    onAddRule: () -> Unit,
    onEditRule: (Long) -> Unit,
    onCategoryClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = currentLocale()
    val sessionDateFormatter = remember(locale) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    }
    val sessionsNewestFirst = remember(state.sessions) { keyedSessionsNewestFirst(state.sessions) }
    val usedBucketsNewestFirst = remember(state.usage.buckets) {
        state.usage.buckets.filter { it.foregroundMillis > 0 }.reversed()
    }
    LazyColumn(modifier.fillMaxSize()) {
        item {
            PeriodSelector(
                selected = state.period.kind,
                onSelect = { onEvent(AppDetailEvent.SelectKind(it)) },
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        item {
            PeriodNavigator(
                period = state.period,
                today = state.today,
                canGoBack = state.canGoBack,
                canGoForward = state.canGoForward,
                onPrevious = { onEvent(AppDetailEvent.Previous) },
                onNext = { onEvent(AppDetailEvent.Next) },
                onNow = { onEvent(AppDetailEvent.GoToNow) },
                onTitleClick = onPickPeriod,
            )
        }
        item { Header(state, onCategoryClick, onSuggestion = { onEvent(AppDetailEvent.SetCategory(it)) }) }
        ruleRows(state, onAddRule, onEditRule)
        if (state.showsSessions) {
            sessionRows(state, sessionsNewestFirst, sessionDateFormatter)
        } else {
            bucketRows(state, usedBucketsNewestFirst)
        }
    }
}

/**
 * DET-05 / DET-04: today's goals and limits this app counts toward, the nearest limit marked, and a way to add one.
 * They always describe today, whatever period the chart shows.
 */
private fun LazyListScope.ruleRows(state: AppDetailUiState.Success, onAddRule: () -> Unit, onEditRule: (Long) -> Unit) {
    item { SectionHeader(stringResource(R.string.appdetail_goals_today)) }
    if (state.app.isExcluded) {
        item {
            Text(
                stringResource(R.string.appdetail_hidden_no_goals),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
    val nearest = state.nearestLimit
    items(state.rules, key = { "rule-${it.rule.id}" }) { item ->
        RuleProgressRow(
            modifier = Modifier.animateItem(),
            progress = item.progress,
            targetName = item.target.name,
            packageName = item.target.packageName,
            categoryColorArgb = item.target.categoryColorArgb,
            isMissing = item.target.isMissing,
            note = stringResource(R.string.appdetail_nearest_limit)
                .takeIf { item == nearest && state.rules.count { it.rule.type.isCap } > 1 },
            onClick = { onEditRule(item.rule.id) },
        )
    }
    item {
        ListItem(
            content = { Text(stringResource(R.string.appdetail_add_goal)) },
            leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
            modifier = Modifier.clickable(onClick = onAddRule),
        )
        HorizontalDivider()
    }
}

internal data class KeyedSession(val key: String, val session: UsageSession)

/**
 * Newest first, with a unique composite key per session even if another device recorded the same
 * [UsageSession.packageName] at the exact same [UsageSession.startMillis].
 */
internal fun keyedSessionsNewestFirst(sessions: List<UsageSession>): List<KeyedSession> {
    if (sessions.isEmpty()) return emptyList()
    val seen = HashMap<String, Int>(sessions.size)
    val keyed = ArrayList<KeyedSession>(sessions.size)
    for (session in sessions) {
        val baseKey = "${session.startMillis}:${session.packageName}"
        val occurrence = seen[baseKey] ?: 0
        seen[baseKey] = occurrence + 1
        val key = if (occurrence == 0) baseKey else "$baseKey:$occurrence"
        keyed.add(KeyedSession(key, session))
    }
    keyed.reverse()
    return keyed
}

private fun LazyListScope.sessionRows(
    state: AppDetailUiState.Success,
    sessionsNewestFirst: List<KeyedSession>,
    dateFormatter: DateTimeFormatter,
) {
    item { SectionHeader(stringResource(R.string.appdetail_sessions)) }
    if (sessionsNewestFirst.isEmpty()) {
        item { ListItem(content = { Text(stringResource(R.string.appdetail_not_used)) }) }
    }
    items(sessionsNewestFirst, key = { it.key }) { item ->
        val session = item.session
        ListItem(
            content = {
                // Tabular figures keep the times of stacked rows aligned (DES-02).
                Text(
                    "${formatTimeOfDay(session.startMillis)} – ${formatTimeOfDay(session.endMillis)}",
                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                )
            },
            supportingContent = if (state.period !is UsagePeriod.Day) {
                { Text(session.day.format(dateFormatter)) }
            } else {
                null
            },
            // Clipped to the range, like the totals (a session crossing the start of "last 24 h" counts in part).
            trailingContent = {
                Text(formatDurationText(state.usage.range.overlapMillis(session.startMillis, session.endMillis)))
            },
        )
    }
}

/** Week / Month / 7 d: one row per day; Year: one row per month. Newest first, only buckets with usage. */
private fun LazyListScope.bucketRows(state: AppDetailUiState.Success, used: List<BucketTotal>) {
    item {
        SectionHeader(
            stringResource(
                if (state.period.bucketSize == BucketSize.MONTH) {
                    R.string.appdetail_by_month
                } else {
                    R.string.appdetail_by_day
                },
            ),
        )
    }
    if (used.isEmpty()) {
        item { ListItem(content = { Text(stringResource(R.string.appdetail_not_used)) }) }
    }
    items(used, key = { it.bucket.fromMillis }) { bucket -> BucketRow(bucket, state.period.bucketSize) }
}

@Composable
private fun BucketRow(bucket: BucketTotal, size: BucketSize) {
    val locale = currentLocale()
    val label = when (size) {
        BucketSize.MONTH -> bucket.bucket.start.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale))
        else -> bucket.bucket.start.toLocalDate().format(DateTimeFormatter.ofPattern("EEE d MMM", locale))
    }
    val opens = pluralStringResource(R.plurals.appdetail_opens, bucket.sessionCount, bucket.sessionCount)
    ListItem(
        content = { Text(label) },
        supportingContent = { Text(opens) },
        trailingContent = {
            Text(
                formatDuration(bucket.foregroundMillis),
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
            )
        },
    )
}

@Composable
private fun Header(state: AppDetailUiState.Success, onCategoryClick: (Long) -> Unit, onSuggestion: (Long) -> Unit) {
    val stats = state.usage.stats
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(state.app.packageName, size = 56.dp)
                PeriodStatsSummary(
                    stats = stats,
                    kind = state.period.kind,
                    detail = pluralStringResource(R.plurals.appdetail_opens, stats.opens, stats.opens) + " · " +
                        stringResource(R.string.appdetail_longest, formatDuration(stats.longestSessionMillis)),
                )
            }
            // UX-06: category and "hidden" stay visible as data; they are changed from ⋮.
            // REV-24: a real category opens its detail; the row is a 48 dp touch target.
            val categoryId = state.category?.id
            Row(
                modifier = if (categoryId == null) {
                    Modifier
                } else {
                    Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { onCategoryClick(categoryId) }
                },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CategoryDot(state.category?.colorArgb, size = 12.dp)
                Text(
                    listOfNotNull(
                        state.category?.name ?: stringResource(R.string.appdetail_uncategorized),
                        stringResource(R.string.appdetail_hidden).takeIf { state.app.isExcluded },
                        stringResource(R.string.appdetail_not_installed).takeIf { !state.app.isInstalled },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // CAT-02: an app seen after the first seeding gets the category it would have been seeded into, on a tap.
            state.suggestedCategory?.let { suggestion ->
                SuggestionChip(
                    onClick = { onSuggestion(suggestion.id) },
                    label = { Text(stringResource(R.string.appdetail_suggested_category, suggestion.name)) },
                    icon = { CategoryDot(suggestion.colorArgb, size = 12.dp) },
                )
            }
            PeriodChart(usage = state.usage, today = state.today)
        }
    }
}

@Preview
@Composable
private fun AppDetailPreview() {
    val day = LocalDate.of(2026, 11, 30)
    val zone = ZoneId.systemDefault()
    val now = day.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
    val start = day.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
    val period = UsagePeriod.Day(day)
    val sessions = listOf(
        UsageSession("com.example.chat", start, start + 12 * 60_000, day),
        UsageSession("com.example.chat", start + 3_600_000, start + 3_900_000, day),
    )
    TaskmoniumTheme {
        AppDetailContent(
            uiState = AppDetailUiState.Success(
                app = TrackedApp("com.example.chat", "Chat"),
                period = period,
                today = day,
                canGoBack = true,
                canGoForward = false,
                usage = PeriodUsage(
                    period = period,
                    range = period.range(now, zone),
                    apps = emptyList(),
                    buckets = period.buckets(now, zone).map { b ->
                        val minutes = if (b.start.hour in 9..10) 9L else 0L
                        BucketTotal(b, minutes * 60_000, 1, isCurrent = now in b.fromMillis until b.toMillis)
                    },
                    stats = PeriodStats(17 * 60_000L, 2, 12 * 60_000L, null, 0, 25 * 60_000L, isPartial = true),
                    firstRecordedDay = day.minusDays(10),
                ),
                sessions = sessions,
            ),
            onEvent = {},
            onBack = {},
        )
    }
}
