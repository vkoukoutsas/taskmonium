package com.vkoukoutsas.taskmonium.feature.appdetail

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
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.Bar
import com.vkoukoutsas.taskmonium.core.designsystem.component.BarChart
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.DayTotal
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.ui.AppIcon
import com.vkoukoutsas.taskmonium.core.ui.formatDurationForAccessibility
import com.vkoukoutsas.taskmonium.core.ui.formatDurationText
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun AppDetailScreen(onBack: () -> Unit, viewModel: AppDetailViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    AppDetailContent(uiState = uiState, onEvent = viewModel::onEvent, onBack = onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppDetailContent(
    uiState: AppDetailUiState,
    onEvent: (AppDetailEvent) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        (uiState as? AppDetailUiState.Success)?.app?.label.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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

            is AppDetailUiState.Success -> LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                item { Header(uiState) }
                item { WeekCard(uiState) }
                item {
                    ListItem(
                        headlineContent = { Text("Hide from screen time") },
                        supportingContent = { Text("Leave this app out of totals and lists") },
                        trailingContent = {
                            Switch(
                                checked = uiState.app.isExcluded,
                                onCheckedChange = { onEvent(AppDetailEvent.SetHidden(it)) },
                            )
                        },
                        modifier = Modifier.clickable { onEvent(AppDetailEvent.SetHidden(!uiState.app.isExcluded)) },
                    )
                    // TODO(CAT-03): "Category" row -> pick a category.  TODO(GOAL-02): "Set a goal or limit".
                    HorizontalDivider()
                }
                item {
                    Text(
                        "Sessions · ${uiState.date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                if (uiState.sessions.isEmpty()) {
                    item { ListItem(headlineContent = { Text("Not used on this day") }) }
                }
                items(uiState.sessions.reversed(), key = { it.startMillis }) { session ->
                    ListItem(
                        headlineContent = {
                            // Tabular figures keep the times of stacked rows aligned (DES-02).
                            Text(
                                "${formatTimeOfDay(session.startMillis)} – ${formatTimeOfDay(session.endMillis)}",
                                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                            )
                        },
                        trailingContent = { Text(formatDurationText(session.durationMillis)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Header(state: AppDetailUiState.Success) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(state.app.packageName, size = 56.dp)
        Column {
            Text(formatDurationText(state.dayTotalMillis), style = MaterialTheme.typography.headlineMedium)
            Text(
                formatDurationText(state.longestSessionMillis, prefix = "${state.sessions.size} opens · longest "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!state.app.isInstalled) {
                Text("No longer installed", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun WeekCard(state: AppDetailUiState.Success) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                formatDurationText(state.weekAverageMillis, prefix = "Last 7 days · avg ", suffix = "/day"),
                style = MaterialTheme.typography.titleSmall,
            )
            BarChart(
                bars = state.week.map {
                    Bar(
                        label = it.date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                        value = it.foregroundMillis.toFloat(),
                        highlighted = it.date == state.date,
                    )
                },
                contentDescription = "Daily average ${formatDurationForAccessibility(state.weekAverageMillis)}",
            )
        }
    }
}

@Preview
@Composable
private fun AppDetailPreview() {
    val day = LocalDate.of(2026, 11, 30)
    val start = day.atTime(9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    TaskmoniumTheme {
        AppDetailContent(
            uiState = AppDetailUiState.Success(
                app = TrackedApp("com.example.chat", "Chat"),
                date = day,
                week = (6 downTo 0).map { DayTotal(day.minusDays(it.toLong()), (20L + it * 9) * 60_000, 5) },
                sessions = listOf(
                    UsageSession("com.example.chat", start, start + 12 * 60_000, day),
                    UsageSession("com.example.chat", start + 3_600_000, start + 3_900_000, day),
                ),
            ),
            onEvent = {},
            onBack = {},
        )
    }
}
