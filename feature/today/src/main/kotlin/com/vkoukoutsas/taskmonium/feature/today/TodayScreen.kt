package com.vkoukoutsas.taskmonium.feature.today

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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.Bar
import com.vkoukoutsas.taskmonium.core.designsystem.component.BarChart
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.DailyUsage
import com.vkoukoutsas.taskmonium.core.model.DayTotal
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.ui.AppUsageRow
import com.vkoukoutsas.taskmonium.core.ui.formatDurationForAccessibility
import com.vkoukoutsas.taskmonium.core.ui.formatDurationText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun TodayScreen(
    onAppClick: (packageName: String, date: LocalDate) -> Unit,
    onGrantAccessClick: () -> Unit,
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
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodayContent(
    uiState: TodayUiState,
    onEvent: (TodayEvent) -> Unit,
    onAppClick: (packageName: String, date: LocalDate) -> Unit,
    onGrantAccessClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Screen time") },
                actions = {
                    if (uiState is TodayUiState.Success) {
                        IconButton(onClick = { onEvent(TodayEvent.Refresh) }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                        }
                    }
                },
            )
        },
    ) { padding ->
        when (uiState) {
            TodayUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            TodayUiState.NoUsageAccess -> EmptyState(
                icon = Icons.Outlined.Lock,
                title = "Usage access is off",
                body = "Taskmonium can't see app usage until you allow \"Usage access\" in Android settings.",
                actionLabel = "Allow usage access",
                onAction = onGrantAccessClick,
                modifier = Modifier.padding(padding),
            )

            is TodayUiState.Success -> PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = { onEvent(TodayEvent.Refresh) },
                modifier = Modifier.padding(padding),
            ) {
                DayUsageList(uiState, onEvent, onAppClick)
            }
        }
    }
}

@Composable
private fun DayUsageList(
    state: TodayUiState.Success,
    onEvent: (TodayEvent) -> Unit,
    onAppClick: (String, LocalDate) -> Unit,
) {
    val maxMillis = state.usage.apps.maxOfOrNull { it.foregroundMillis }?.takeIf { it > 0 } ?: 1L
    LazyColumn(Modifier.fillMaxSize()) {
        item { DayNavigator(state, onEvent) }
        item { TotalCard(state) }
        if (state.usage.apps.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Outlined.HourglassEmpty,
                    title = "No usage recorded",
                    body = if (state.isToday) {
                        "Use your phone for a bit, then pull down to refresh."
                    } else {
                        "Android only keeps detailed usage for about a week; older days appear here once tracked."
                    },
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
        items(state.usage.apps, key = { it.app.packageName }) { usage ->
            AppUsageRow(
                usage = usage,
                fractionOfMax = usage.foregroundMillis.toFloat() / maxMillis,
                onClick = { onAppClick(usage.app.packageName, state.date) },
            )
        }
        // TODO(GOAL-05): goal/limit badges on rows once rules exist.
    }
}

@Composable
private fun DayNavigator(state: TodayUiState.Success, onEvent: (TodayEvent) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onEvent(TodayEvent.PreviousDay) }, enabled = state.canGoBack) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous day")
        }
        Text(
            text = dayTitle(state.date, state.isToday),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (!state.isToday) {
            TextButton(onClick = { onEvent(TodayEvent.GoToToday) }) { Text("Today") }
        }
        IconButton(onClick = { onEvent(TodayEvent.NextDay) }, enabled = state.canGoForward) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next day")
        }
    }
}

@Composable
private fun TotalCard(state: TodayUiState.Success) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                formatDurationText(state.usage.totalForegroundMillis),
                style = MaterialTheme.typography.displaySmall,
            )
            Text(
                "${state.usage.apps.size} apps · ${state.usage.totalSessions} opens",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BarChart(
                bars = state.week.map { day ->
                    Bar(
                        label = day.date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                        value = day.foregroundMillis.toFloat(),
                        highlighted = day.date == state.date,
                    )
                },
                contentDescription = "Last 7 days: " + state.week.joinToString { day ->
                    "${day.date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())} " +
                        formatDurationForAccessibility(day.foregroundMillis)
                },
                height = 96.dp,
            )
        }
    }
}

private fun dayTitle(date: LocalDate, isToday: Boolean): String = when {
    isToday -> "Today"
    date == LocalDate.now().minusDays(1) -> "Yesterday"
    else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
}

@Preview
@Composable
private fun TodayPreview() {
    val today = LocalDate.of(2026, 11, 30)
    TaskmoniumTheme {
        TodayContent(
            uiState = TodayUiState.Success(
                date = today,
                isToday = true,
                canGoBack = true,
                canGoForward = false,
                usage = DailyUsage(
                    today,
                    listOf(
                        AppUsage(TrackedApp("a", "Chat"), 95 * 60_000L, 31, 0),
                        AppUsage(TrackedApp("b", "Video"), 52 * 60_000L, 4, 0),
                        AppUsage(TrackedApp("c", "Browser"), 18 * 60_000L, 9, 0),
                    ),
                ),
                week = (6 downTo 0).map { DayTotal(today.minusDays(it.toLong()), (60L + it * 17) * 60_000, 10) },
                isRefreshing = false,
            ),
            onEvent = {},
            onAppClick = { _, _ -> },
            onGrantAccessClick = {},
        )
    }
}
