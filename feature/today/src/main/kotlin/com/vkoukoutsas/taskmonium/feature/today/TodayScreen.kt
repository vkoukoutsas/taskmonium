package com.vkoukoutsas.taskmonium.feature.today

import android.content.res.Resources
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
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.BucketTotal
import com.vkoukoutsas.taskmonium.core.model.OtherUsage
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.PeriodStats
import com.vkoukoutsas.taskmonium.core.model.PeriodUsage
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.ui.AppUsageRow
import com.vkoukoutsas.taskmonium.core.ui.CategoryBreakdownBar
import com.vkoukoutsas.taskmonium.core.ui.PeriodChart
import com.vkoukoutsas.taskmonium.core.ui.PeriodNavigator
import com.vkoukoutsas.taskmonium.core.ui.PeriodPickerDialog
import com.vkoukoutsas.taskmonium.core.ui.PeriodSelector
import com.vkoukoutsas.taskmonium.core.ui.PeriodStatsSummary
import com.vkoukoutsas.taskmonium.core.ui.ScreenTimeViewSwitch
import com.vkoukoutsas.taskmonium.core.ui.breakdownSegments
import com.vkoukoutsas.taskmonium.core.ui.formatDuration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
internal fun TodayScreen(
    onAppClick: (packageName: String, kind: PeriodKind, anchor: LocalDate) -> Unit,
    onGrantAccessClick: () -> Unit,
    onShowCategories: () -> Unit = {},
    onOpenFitness: () -> Unit = {},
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
) {
    var showPicker by rememberSaveable { mutableStateOf(false) }
    // UX-33: the app bar scrolls away with the content and comes back on the first scroll up.
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column {
                // UX-03: no refresh icon. Data refreshes hourly and on resume; pull-to-refresh and the "Retry"
                // banner remain, and TalkBack gets a "Refresh" action on the list.
                TopAppBar(title = { Text(stringResource(R.string.today_title)) }, scrollBehavior = scrollBehavior)
                // FIT-10: Categories live inside the Screen time tab.
                ScreenTimeViewSwitch(
                    showingCategories = false,
                    onApps = {},
                    onCategories = onShowCategories,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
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
                    UsageList(uiState, onEvent, onAppClick, onPickPeriod = { showPicker = true }, onOpenFitness)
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
private fun UsageList(
    state: TodayUiState.Success,
    onEvent: (TodayEvent) -> Unit,
    onAppClick: (String, PeriodKind, LocalDate) -> Unit,
    onPickPeriod: () -> Unit,
    onOpenFitness: () -> Unit,
) {
    val apps = state.usage.apps
    val maxMillis = apps.maxOfOrNull { it.foregroundMillis }?.takeIf { it > 0 } ?: 1L
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            PeriodSelector(
                selected = state.period.kind,
                onSelect = { onEvent(TodayEvent.SelectKind(it)) },
                modifier = Modifier.padding(top = 4.dp),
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
        item { TotalCard(state) }
        if (state.showsRules) item { RulesSummary(state) }
        state.fitness?.takeIf { state.showsFitness }?.let { fitness ->
            item { FitnessTodayCard(fitness, onOpenFitness) }
        }
        if (apps.isEmpty() && state.usage.other.isEmpty) {
            item { NoDataState(state) }
        }

        items(apps, key = { it.app.packageName }) { usage ->
            AppUsageRow(
                usage = usage,
                modifier = Modifier.animateItem(),
                fractionOfMax = usage.foregroundMillis.toFloat() / maxMillis,
                onClick = { onAppClick(usage.app.packageName, state.period.kind, state.period.anchor(state.today)) },
                limitBadge = state.limitBadge(usage.app.packageName),
            )
        }
        if (!state.usage.other.isEmpty) {
            item(key = OtherUsage.PACKAGE) { OtherUsageRow(state.usage.other, Modifier.animateItem()) }
        }
    }
}

@Composable
private fun TotalCard(state: TodayUiState.Success) {
    val stats = state.usage.stats
    val apps = state.usage.apps.size
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PeriodStatsSummary(
                stats = stats,
                kind = state.period.kind,
                detail = totalDetail(LocalResources.current, apps, stats.opens, state.usage.unlocks),
            )
            PeriodChart(usage = state.usage, today = state.today)
            // TODAY-05 / CAT-04: by category; Other (not-tracked apps) only where it is part of the total.
            val other = state.usage.other.takeUnless { it.isApproximate }?.totalMillis ?: 0
            CategoryBreakdownBar(breakdownSegments(LocalResources.current, state.categoryGroups, other))
        }
    }
}

/** "3 apps · 12 opens · 40 unlocks"; unlocks only once any are recorded (TRK-06). */
internal fun totalDetail(res: Resources, apps: Int, opens: Int, unlocks: Int?): String = listOfNotNull(
    res.getQuantityString(R.plurals.today_apps, apps, apps),
    res.getQuantityString(R.plurals.today_opens, opens, opens),
    unlocks?.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.today_unlocks, it, it) },
).joinToString(" · ")

/** GOAL-04: "2 of 3 limits respected · 1 of 2 goals reached" for today. Details are on the Goals tab. */
@Composable
private fun RulesSummary(state: TodayUiState.Success) {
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
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp).semantics(mergeDescendants = true) {},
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
