@file:Suppress("TooManyFunctions") // one small composable per section

package com.vkoukoutsas.taskmonium.feature.today

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.Bar
import com.vkoukoutsas.taskmonium.core.designsystem.component.BarChart
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.BucketSize
import com.vkoukoutsas.taskmonium.core.model.BucketTotal
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CategoryUsage
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.PeriodStats
import com.vkoukoutsas.taskmonium.core.model.PeriodUsage
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.ui.AppUsageRow
import com.vkoukoutsas.taskmonium.core.ui.CategoryDot
import com.vkoukoutsas.taskmonium.core.ui.PeriodDropdown
import com.vkoukoutsas.taskmonium.core.ui.PeriodNavigator
import com.vkoukoutsas.taskmonium.core.ui.PeriodPickerDialog
import com.vkoukoutsas.taskmonium.core.ui.PeriodStatsSummary
import com.vkoukoutsas.taskmonium.core.ui.UsageDonut
import com.vkoukoutsas.taskmonium.core.ui.bucketLabel
import com.vkoukoutsas.taskmonium.core.ui.chartSummary
import com.vkoukoutsas.taskmonium.core.ui.formatDuration
import com.vkoukoutsas.taskmonium.core.ui.formatDurationForAccessibility
import com.vkoukoutsas.taskmonium.core.ui.formatDurationText
import com.vkoukoutsas.taskmonium.core.ui.periodTitle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun TodayScreen(
    onAppClick: (packageName: String, kind: PeriodKind, anchor: LocalDate) -> Unit,
    onGrantAccessClick: () -> Unit,
    onShowCategories: () -> Unit = {},
    onOpenFitness: () -> Unit = {},
    onOpenGoals: () -> Unit = {},
    onCategoryClick: ((categoryId: Long, kind: PeriodKind, anchor: LocalDate) -> Unit)? = null,
    viewModel: TodayViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onEvent(TodayEvent.Resumed)
        onPauseOrDispose { }
    }
    TodayContent(
        uiState = uiState,
        onEvent = viewModel::onEvent,
        onAppClick = onAppClick,
        onGrantAccessClick = onGrantAccessClick,
        onShowCategories = onShowCategories,
        onOpenFitness = onOpenFitness,
        onOpenGoals = onOpenGoals,
        onCategoryClick = onCategoryClick,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodayContent(
    uiState: TodayUiState,
    onEvent: (TodayEvent) -> Unit,
    onAppClick: (packageName: String, kind: PeriodKind, anchor: LocalDate) -> Unit,
    onGrantAccessClick: () -> Unit,
    modifier: Modifier = Modifier,
    onShowCategories: () -> Unit = {},
    onOpenFitness: () -> Unit = {},
    onOpenGoals: () -> Unit = {},
    onCategoryClick: ((categoryId: Long, kind: PeriodKind, anchor: LocalDate) -> Unit)? = null,
) {
    var showPicker by rememberSaveable { mutableStateOf(false) }
    // UX-33: the app bar scrolls away with the content and comes back on the first scroll up.
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            // UX-03: no refresh icon. Data refreshes hourly and on resume; pull-to-refresh and the "Retry"
            // banner remain, and TalkBack gets a "Refresh" action on the list.
            // TODAY-06: one view for categories and apps; category management stays one tap away.
            TopAppBar(
                title = { Text(stringResource(R.string.today_title)) },
                actions = {
                    IconButton(onClick = onShowCategories) {
                        Icon(
                            Icons.Outlined.Category,
                            contentDescription = stringResource(R.string.today_manage_categories),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        when (uiState) {
            TodayUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            TodayUiState.NoUsageAccess -> EmptyState(
                icon = Icons.Outlined.Lock,
                title = stringResource(R.string.today_no_access_title),
                body = stringResource(R.string.today_no_access_body),
                actionLabel = stringResource(R.string.today_allow_access),
                onAction = onGrantAccessClick,
                modifier = Modifier.padding(padding),
            )

            is TodayUiState.Success -> {
                val refreshLabel = stringResource(R.string.today_refresh)
                PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = { onEvent(TodayEvent.Refresh) },
                    modifier = Modifier.padding(padding).semantics {
                        customActions = listOf(
                            CustomAccessibilityAction(refreshLabel) {
                                onEvent(TodayEvent.Refresh)
                                true
                            },
                        )
                    },
                ) {
                    UsageList(
                        state = uiState,
                        onEvent = onEvent,
                        onAppClick = onAppClick,
                        onPickPeriod = { showPicker = true },
                        onOpenFitness = onOpenFitness,
                        onOpenGoals = onOpenGoals,
                        onCategoryClick = onCategoryClick,
                    )
                }
                if (showPicker) {
                    PeriodPickerDialog(
                        period = uiState.period,
                        today = uiState.today,
                        firstRecordedDay = uiState.usage.firstRecordedDay,
                        onSelect = {
                            onEvent(TodayEvent.SelectPeriod(it))
                            showPicker = false
                        },
                        onDismiss = { showPicker = false },
                    )
                }
            }
        }
    }
}

@Composable
@Suppress("CyclomaticComplexMethod") // one branch per optional section of the list
private fun UsageList(
    state: TodayUiState.Success,
    onEvent: (TodayEvent) -> Unit,
    onAppClick: (String, PeriodKind, LocalDate) -> Unit,
    onPickPeriod: () -> Unit,
    onOpenFitness: () -> Unit,
    onOpenGoals: () -> Unit,
    onCategoryClick: ((Long, PeriodKind, LocalDate) -> Unit)?,
) {
    val groups = state.displayedGroups
    val searching = state.searchQuery.isNotBlank()
    val maxMillis = state.breakdown.maxOfOrNull { g -> g.apps.maxOfOrNull { it.foregroundMillis } ?: 0 }
        ?.takeIf { it > 0 } ?: 1L
    var expanded by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val anchor = state.period.anchor(state.today)
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            PeriodDropdown(
                selected = state.period.kind,
                onSelect = { onEvent(TodayEvent.SelectKind(it)) },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
            )
        }
        if (state.devices.isShown) {
            item { DeviceFilterRow(state.devices, onSelect = { onEvent(TodayEvent.SelectDevices(it)) }) }
        }
        item {
            PeriodNavigator(
                period = state.period,
                today = state.today,
                canGoBack = state.canGoBack,
                canGoForward = state.canGoForward,
                onPrevious = { onEvent(TodayEvent.Previous) },
                onNext = { onEvent(TodayEvent.Next) },
                onNow = { onEvent(TodayEvent.GoToNow) },
                onTitleClick = onPickPeriod,
            )
        }
        if (state.refreshStatus.needsAttention && !state.isRefreshing) {
            item { RefreshStatusRow(state.refreshStatus, onRetry = { onEvent(TodayEvent.Refresh) }) }
        }
        item { TotalCard(state, onEvent) }
        if (state.breakdown.isNotEmpty()) {
            item(key = "donut") {
                DonutCard(
                    state,
                    onCategory = { category ->
                        val key = groupKey(category?.id)
                        if (key !in expanded) expanded = expanded + key
                    },
                    onApp = { onAppClick(it, state.period.kind, anchor) },
                )
            }
        }
        if (state.showsRules) item { RulesSummary(state, onOpenGoals) }
        state.fitness?.takeIf { state.showsFitness }?.let { fitness ->
            item { FitnessTodayCard(fitness, onOpenFitness) }
        }
        if (state.breakdown.isNotEmpty() || searching) {
            item { SearchAndSortControls(state.searchQuery, state.sortOrder, onEvent) }
        }
        if (state.breakdown.isEmpty()) {
            item { NoDataState(state) }
        } else if (groups.isEmpty() && searching) {
            item {
                NoMatchingAppsState(
                    query = state.searchQuery.trim(),
                    onClear = { onEvent(TodayEvent.SearchQueryChanged("")) },
                )
            }
        }

        // TODAY-06: the categories with a dropdown each for their apps; Other (uncategorized and hidden apps) last.
        groups.forEach { group ->
            val key = groupKey(group.category?.id)
            val open = searching || key in expanded
            item(key = key) {
                CategoryGroupRow(
                    group = group,
                    totalMillis = state.breakdownMillis,
                    expanded = open,
                    onToggle = { expanded = if (key in expanded) expanded - key else expanded + key },
                    onOpen = group.category?.let { category ->
                        onCategoryClick?.let { navigate -> { navigate(category.id, state.period.kind, anchor) } }
                    },
                    modifier = Modifier.animateItem(),
                )
            }
            if (open) {
                items(group.apps, key = { "$key/${it.app.packageName}" }) { usage ->
                    AppUsageRow(
                        usage = usage,
                        modifier = Modifier.animateItem().padding(start = 16.dp),
                        fractionOfMax = usage.foregroundMillis.toFloat() / maxMillis,
                        onClick = { onAppClick(usage.app.packageName, state.period.kind, anchor) },
                        limitBadge = state.limitBadge(usage.app.packageName),
                    )
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

private fun groupKey(id: Long?): String = "group/${id ?: "other"}"

/** TODAY-06: the donut with the total in the middle; a category arc opens its row, an app arc the app. */
@Composable
private fun DonutCard(state: TodayUiState.Success, onCategory: (Category?) -> Unit, onApp: (String) -> Unit) {
    val background = MaterialTheme.colorScheme.surfaceContainerHighest
    Card(
        colors = CardDefaults.cardColors(containerColor = background),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UsageDonut(
                groups = state.breakdown,
                centerText = formatDuration(state.breakdownMillis),
                onCategoryClick = onCategory,
                onAppClick = onApp,
                background = background,
            )
            if (state.otherHasHiddenApps) {
                Text(
                    stringResource(R.string.today_other_hidden_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A category (or Other) with its time and share; tapping shows or hides its apps, ↗ opens the category. */
@Composable
private fun CategoryGroupRow(
    group: CategoryUsage,
    totalMillis: Long,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpen: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val res = LocalResources.current
    val name = group.category?.name ?: stringResource(R.string.today_other)
    val percent = if (totalMillis > 0) (group.foregroundMillis * PERCENT / totalMillis.toDouble()).roundToInt() else 0
    val apps = res.getQuantityString(R.plurals.today_apps, group.apps.size, group.apps.size)
    val toggleLabel = stringResource(if (expanded) R.string.today_hide_apps else R.string.today_show_apps)
    ListItem(
        modifier = modifier
            .clickable(onClickLabel = toggleLabel, onClick = onToggle)
            .semantics(mergeDescendants = true) {
                contentDescription = "$name, ${formatDurationForAccessibility(res, group.foregroundMillis)}, " +
                    "$percent %, $apps"
                stateDescription = toggleLabel
            },
        leadingContent = { CategoryDot(group.category?.colorArgb, size = 16.dp) },
        content = { Text(name, style = MaterialTheme.typography.titleMedium) },
        supportingContent = { Text("$apps · $percent %") },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatDurationText(group.foregroundMillis), style = MaterialTheme.typography.titleMedium)
                if (onOpen != null) {
                    IconButton(onClick = onOpen) {
                        Icon(
                            Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = stringResource(R.string.today_open_category, name),
                        )
                    }
                }
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                )
            }
        },
    )
}

@Composable
private fun TotalCard(state: TodayUiState.Success, onEvent: (TodayEvent) -> Unit) {
    val stats = state.usage.stats
    val apps = state.usage.apps.size
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PeriodStatsSummary(
                stats = stats,
                kind = state.period.kind,
                detail = totalDetail(LocalResources.current, apps, stats.opens, state.usage.unlocks),
            )
            TodayPeriodChart(
                usage = state.usage,
                today = state.today,
                selectedIndex = state.selectedBucketIndex,
                onBarClick = { onEvent(TodayEvent.SelectBucket(it)) },
            )
            state.selectedBucketIndex?.let { index ->
                state.selectedBucket?.let { bucket ->
                    SelectedBucketReadout(
                        bucket = bucket,
                        kind = state.period.kind,
                        canDrillDown = state.canDrillSelectedBucket,
                        onDrillDown = { onEvent(TodayEvent.DrillIntoBucket(index)) },
                        onClear = { onEvent(TodayEvent.SelectBucket(null)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TodayPeriodChart(usage: PeriodUsage, today: LocalDate, selectedIndex: Int?, onBarClick: (Int) -> Unit) {
    val res = LocalResources.current
    val locale = res.configuration.locales[0]
    val size = usage.period.bucketSize
    val count = usage.buckets.size
    BarChart(
        bars = usage.buckets.map { b ->
            Bar(
                label = bucketLabel(b.bucket, size, count, locale),
                value = b.foregroundMillis.toFloat(),
                highlighted = b.isCurrent,
            )
        },
        contentDescription = chartSummary(res, usage, periodTitle(res, usage.period, today)),
        height = CHART_HEIGHT_DP.dp,
        valueLabel = { formatDuration(it.toLong()) },
        selectedIndex = selectedIndex,
        onBarClick = onBarClick,
    )
}

@Composable
private fun SelectedBucketReadout(
    bucket: BucketTotal,
    kind: PeriodKind,
    canDrillDown: Boolean,
    onDrillDown: () -> Unit,
    onClear: () -> Unit,
) {
    val label = bucketReadoutLabel(LocalResources.current, bucket, kind)
    Surface(
        shape = RoundedCornerShape(READOUT_CORNER_DP.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    formatDurationText(bucket.foregroundMillis),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (canDrillDown) {
                TextButton(onClick = onDrillDown) { Text(stringResource(R.string.today_view_day)) }
            }
            IconButton(onClick = onClear) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.today_clear_selection))
            }
        }
    }
}

@Composable
private fun SearchAndSortControls(searchQuery: String, sortOrder: AppSortOrder, onEvent: (TodayEvent) -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { onEvent(TodayEvent.SearchQueryChanged(it)) },
            placeholder = { Text(stringResource(R.string.today_search_apps)) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                {
                    IconButton(onClick = { onEvent(TodayEvent.SearchQueryChanged("")) }) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.today_clear_search),
                        )
                    }
                }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppSortOrder.entries.forEach { order ->
                FilterChip(
                    selected = sortOrder == order,
                    onClick = { onEvent(TodayEvent.SelectSortOrder(order)) },
                    label = { Text(stringResource(sortLabelRes(order))) },
                )
            }
        }
    }
}

@Composable
private fun NoMatchingAppsState(query: String, onClear: () -> Unit) {
    EmptyState(
        icon = Icons.Outlined.Search,
        title = stringResource(R.string.today_no_matching_apps_title),
        body = stringResource(R.string.today_no_matching_apps_body, query),
        actionLabel = stringResource(R.string.today_clear_search),
        onAction = onClear,
        modifier = Modifier.padding(vertical = 24.dp),
    )
}

internal fun bucketReadoutLabel(res: Resources, bucket: BucketTotal, kind: PeriodKind): String {
    val locale = res.configuration.locales[0]
    val start = bucket.bucket.start
    return when (kind.bucketSize) {
        BucketSize.HOUR -> {
            val timeFmt = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
            val time = timeFmt.format(start)
            if (kind == PeriodKind.DAY) {
                val end = timeFmt.format(start.plusHours(1))
                "$time – $end"
            } else {
                val day = start.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
                "$day, $time"
            }
        }

        BucketSize.DAY -> DateTimeFormatter.ofPattern("EEE, d MMM", locale).format(start)

        BucketSize.MONTH -> DateTimeFormatter.ofPattern("LLLL yyyy", locale).format(start)
    }
}

private fun sortLabelRes(order: AppSortOrder): Int = when (order) {
    AppSortOrder.TIME -> R.string.today_sort_time
    AppSortOrder.OPENS -> R.string.today_sort_opens
    AppSortOrder.NAME -> R.string.today_sort_name
}

private const val CHART_HEIGHT_DP = 112
private const val READOUT_CORNER_DP = 12
private const val PERCENT = 100

/** "3 apps · 12 opens · 40 unlocks"; unlocks only once any are recorded (TRK-06). */
internal fun totalDetail(res: Resources, apps: Int, opens: Int, unlocks: Int?): String = listOfNotNull(
    res.getQuantityString(R.plurals.today_apps, apps, apps),
    res.getQuantityString(R.plurals.today_opens, opens, opens),
    unlocks?.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.today_unlocks, it, it) },
).joinToString(" · ")

/** GOAL-04: "2 of 3 limits respected · 1 of 2 goals reached" for today. Details are on the Goals tab. */
@Composable
private fun RulesSummary(state: TodayUiState.Success, onOpenGoals: () -> Unit) {
    val res = LocalResources.current
    val parts = listOfNotNull(
        state.limits.takeIf { it.isNotEmpty() }?.let {
            res.getQuantityString(R.plurals.today_limits_respected, it.size, state.limitsRespected, it.size)
        },
        state.goals.takeIf { it.isNotEmpty() }?.let {
            res.getQuantityString(R.plurals.today_goals_reached, it.size, state.goalsReached, it.size)
        },
    )
    if (parts.isEmpty()) return
    // REV-24: the summary opens the Goals tab, where the details are.
    Card(onClick = onOpenGoals, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Icon(Icons.Outlined.Flag, contentDescription = null)
            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** TRK-13: a failed or overdue refresh is visible, with the time of the data shown and a retry. */
@Composable
private fun RefreshStatusRow(status: RefreshStatus, onRetry: () -> Unit) {
    val failed = status.lastAttemptFailed
    val since = status.lastSuccessAt?.let { stringResource(R.string.today_showing_since, formatRefreshTime(it)) }
    val text = when {
        failed -> listOfNotNull(stringResource(R.string.today_refresh_failed), since).joinToString(" ")
        since != null -> stringResource(R.string.today_not_updated) + " " + since
        else -> stringResource(R.string.today_never_read)
    }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (failed) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Icon(
                if (failed) Icons.Outlined.ErrorOutline else Icons.Outlined.Schedule,
                contentDescription = null,
            )
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(12.dp))
            TextButton(onClick = onRetry) { Text(stringResource(R.string.today_retry)) }
        }
    }
}

private fun formatRefreshTime(millis: Long): String {
    val time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val sameDay = time.toLocalDate() == LocalDate.now(time.zone)
    val formatter = if (sameDay) {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    } else {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    }
    return time.format(formatter)
}

@Composable
private fun NoDataState(state: TodayUiState.Success) {
    val firstDay = state.usage.firstRecordedDay
    val started = firstDay?.let {
        val date = it.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
        stringResource(R.string.today_tracking_started, date)
    }
    val hint = stringResource(R.string.today_no_data_hint).takeIf { state.isCurrent }
    val osKeepsWeek = stringResource(R.string.today_os_keeps_week)
    EmptyState(
        icon = Icons.Outlined.HourglassEmpty,
        title = stringResource(R.string.today_no_data_title),
        body = listOfNotNull(started, hint).joinToString(" ").ifEmpty { osKeepsWeek },
        modifier = Modifier.padding(vertical = 24.dp),
    )
}

@Preview
@Composable
private fun TodayPreview() {
    val today = LocalDate.of(2026, 11, 30)
    val zone = ZoneId.systemDefault()
    val now = today.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
    val period = UsagePeriod.Week.containing(today.minusDays(7))
    val apps = listOf(
        AppUsage(TrackedApp("a", "Chat"), 9 * 60 * 60_000L, 131, 0),
        AppUsage(TrackedApp("b", "Video"), 5 * 60 * 60_000L, 24, 0),
        AppUsage(TrackedApp("c", "Browser"), 2 * 60 * 60_000L, 49, 0),
    )
    TaskmoniumTheme {
        TodayContent(
            uiState = TodayUiState.Success(
                period = period,
                today = today,
                canGoBack = true,
                canGoForward = true,
                usage = PeriodUsage(
                    period = period,
                    range = period.range(now, zone),
                    apps = apps,
                    buckets = period.buckets(now, zone).mapIndexed { i, b ->
                        BucketTotal(b, (90L + i * 17) * 60_000, 20, isCurrent = false)
                    },
                    stats = PeriodStats(
                        totalMillis = 16 * 60 * 60_000L,
                        opens = 204,
                        longestSessionMillis = 0,
                        dailyAverageMillis = 16 * 60 * 60_000L / 7,
                        averageDays = 7,
                        previousTotalMillis = 18 * 60 * 60_000L,
                        isPartial = false,
                    ),
                    firstRecordedDay = today.minusDays(30),
                ),
                isRefreshing = false,
            ),
            onEvent = {},
            onAppClick = { _, _, _ -> },
            onGrantAccessClick = {},
        )
    }
}
