package com.vkoukoutsas.taskmonium.feature.settings

import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.DiagnosticsReport
import com.vkoukoutsas.taskmonium.core.model.WorkOutcome
import com.vkoukoutsas.taskmonium.core.model.WorkerStatus
import com.vkoukoutsas.taskmonium.core.model.formatBytes
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun DiagnosticsScreen(onBack: () -> Unit, viewModel: DiagnosticsViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleResumeEffect(Unit) {
        viewModel.reload()
        onPauseOrDispose { }
    }
    DiagnosticsContent(
        uiState = uiState,
        onBack = onBack,
        onShare = {
            viewModel.shareText()?.let { text ->
                val send = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Taskmonium diagnostics")
                    .putExtra(Intent.EXTRA_TEXT, text)
                context.startActivity(Intent.createChooser(send, "Share report"))
            }
        },
        onClear = viewModel::clear,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiagnosticsContent(
    uiState: DiagnosticsUiState,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Diagnostics") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onShare, enabled = uiState is DiagnosticsUiState.Ready) {
                        Icon(Icons.Filled.Share, contentDescription = "Share report")
                    }
                },
            )
        },
    ) { padding ->
        when (uiState) {
            DiagnosticsUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }

            is DiagnosticsUiState.Ready -> ReportList(uiState.report, onClear, Modifier.padding(padding))
        }
    }
}

@Composable
private fun ReportList(report: DiagnosticsReport, onClear: () -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(modifier.fillMaxSize()) {
        item {
            Text(
                "Problems Taskmonium noticed on this phone. Nothing leaves the phone unless you share the report; " +
                    "it holds no usage, goals or health data, only app and job states and code locations.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        item { SectionHeader("This phone") }
        item { ListItem(content = { Text("App version") }, supportingContent = { Text(report.appVersion) }) }
        item {
            ListItem(
                content = { Text("Android") },
                supportingContent = { Text("${report.androidRelease} (API ${report.sdkInt}) · ${report.device}") },
            )
        }
        item {
            ListItem(
                content = { Text("Usage last copied") },
                supportingContent = { Text(time(report.lastIngestedAtMillis)) },
            )
        }
        item {
            ListItem(
                content = { Text("Background activity") },
                supportingContent = { Text(bucketText(report.standbyBucket)) },
            )
        }
        item {
            ListItem(
                content = { Text("Database size") },
                supportingContent = { Text(formatBytes(report.databaseSizeBytes)) },
            )
        }
        item { HorizontalDivider() }
        item { SectionHeader("Background jobs") }
        if (report.workers.isEmpty()) item { ListItem(content = { Text("No runs recorded yet") }) }
        items(report.workers, key = { it.name }) { WorkerRow(it) }
        item { HorizontalDivider() }
        item { SectionHeader("Crashes") }
        if (report.crashes.isEmpty()) item { ListItem(content = { Text("None recorded") }) }
        items(report.crashes, key = { "crash-${it.timeMillis}" }) { crash ->
            ListItem(
                content = { Text(crash.trace.lineSequence().firstOrNull().orEmpty().substringAfterLast('.')) },
                supportingContent = { Text("${time(crash.timeMillis)} · ${crash.thread}") },
            )
        }
        item { HorizontalDivider() }
        item { SectionHeader("Stopped by Android") }
        if (report.exits.isEmpty()) item { ListItem(content = { Text("Nothing recorded") }) }
        items(report.exits, key = { "exit-${it.timeMillis}-${it.reason}" }) { exit ->
            ListItem(content = { Text(exit.reason) }, supportingContent = { Text(time(exit.timeMillis)) })
        }
        item {
            TextButton(onClick = onClear, modifier = Modifier.padding(8.dp)) {
                Text("Clear crashes and job results")
            }
        }
    }
}

@Composable
private fun WorkerRow(status: WorkerStatus) {
    val outcome = when (status.lastOutcome) {
        WorkOutcome.SUCCESS -> "OK"
        WorkOutcome.RETRY -> "failed, will retry"
        WorkOutcome.FAILURE -> "failed"
        null -> "not run"
    }
    ListItem(
        content = { Text(status.name) },
        supportingContent = {
            Text(
                "Last run ${time(status.lastRunMillis)}: $outcome" +
                    (status.lastFailureMillis?.let { "\nLast failure ${time(it)} (${status.lastError})" } ?: ""),
            )
        },
    )
}

/** RES-05: what the standby bucket means for history. */
private fun bucketText(bucket: String?): String = when (bucket) {
    null -> "Unknown"

    "Rare", "Restricted" ->
        "$bucket: Android runs Taskmonium's background work about once a day or less. Open the app now and then " +
            "so no usage is lost."

    else -> "$bucket: background work runs normally"
}

private fun time(millis: Long?): String = millis?.let {
    Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(TIME)
} ?: "never"

private val TIME: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

@Preview
@Composable
private fun DiagnosticsPreview() {
    TaskmoniumTheme {
        DiagnosticsContent(
            uiState = DiagnosticsUiState.Ready(
                DiagnosticsReport(
                    generatedAtMillis = 0,
                    appVersion = "0.1.0-dev",
                    androidRelease = "17",
                    sdkInt = 37,
                    device = "Google Pixel 9",
                    databaseSizeBytes = 2_400_000,
                    standbyBucket = "Active",
                    lastIngestedAtMillis = 0,
                    workers = listOf(WorkerStatus("Usage copy", 0, WorkOutcome.SUCCESS, 0)),
                    exits = emptyList(),
                    crashes = emptyList(),
                    copies = emptyList(),
                ),
            ),
            onBack = {},
            onShare = {},
            onClear = {},
        )
    }
}
