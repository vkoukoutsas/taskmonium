package com.vkoukoutsas.taskmonium.feature.settings

import android.content.Intent
import android.content.res.Resources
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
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
    val res = LocalResources.current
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
                    .putExtra(Intent.EXTRA_SUBJECT, res.getString(R.string.settings_diag_subject))
                    .putExtra(Intent.EXTRA_TEXT, text)
                context.startActivity(Intent.createChooser(send, res.getString(R.string.settings_share_report)))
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
                title = { Text(stringResource(R.string.settings_diagnostics)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onShare, enabled = uiState is DiagnosticsUiState.Ready) {
                        Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.settings_share_report))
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
    val res = LocalResources.current
    LazyColumn(modifier.fillMaxSize()) {
        item {
            Text(
                stringResource(R.string.settings_diag_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        item { SectionHeader(stringResource(R.string.settings_this_phone)) }
        item {
            ListItem(
                content = { Text(stringResource(R.string.settings_app_version)) },
                supportingContent = { Text(report.appVersion) },
            )
        }
        item {
            ListItem(
                content = { Text(stringResource(R.string.settings_android)) },
                supportingContent = {
                    val sdk = report.sdkInt
                    Text(stringResource(R.string.settings_android_value, report.androidRelease, sdk, report.device))
                },
            )
        }
        item {
            ListItem(
                content = { Text(stringResource(R.string.settings_usage_copied)) },
                supportingContent = { Text(time(res, report.lastIngestedAtMillis)) },
            )
        }
        item {
            ListItem(
                content = { Text(stringResource(R.string.settings_background_activity)) },
                supportingContent = { Text(bucketText(res, report.standbyBucket)) },
            )
        }
        item {
            ListItem(
                content = { Text(stringResource(R.string.settings_db_size)) },
                supportingContent = { Text(formatBytes(report.databaseSizeBytes)) },
            )
        }
        item { HorizontalDivider() }
        item { SectionHeader(stringResource(R.string.settings_background_jobs)) }
        if (report.workers.isEmpty()) item { ListItem(content = { Text(stringResource(R.string.settings_no_runs)) }) }
        items(report.workers, key = { it.name }) { WorkerRow(it) }
        item { HorizontalDivider() }
        item { SectionHeader(stringResource(R.string.settings_crashes)) }
        if (report.crashes.isEmpty()) {
            item { ListItem(content = { Text(stringResource(R.string.settings_none_recorded)) }) }
        }
        items(report.crashes, key = { "crash-${it.timeMillis}" }) { crash ->
            ListItem(
                content = { Text(crash.trace.lineSequence().firstOrNull().orEmpty().substringAfterLast('.')) },
                supportingContent = { Text("${time(res, crash.timeMillis)} · ${crash.thread}") },
            )
        }
        item { HorizontalDivider() }
        item { SectionHeader(stringResource(R.string.settings_stopped_by_android)) }
        if (report.exits.isEmpty()) {
            item { ListItem(content = { Text(stringResource(R.string.settings_nothing_recorded)) }) }
        }
        items(report.exits, key = { "exit-${it.timeMillis}-${it.reason}" }) { exit ->
            ListItem(content = { Text(exit.reason) }, supportingContent = { Text(time(res, exit.timeMillis)) })
        }
        item {
            TextButton(onClick = onClear, modifier = Modifier.padding(8.dp)) {
                Text(stringResource(R.string.settings_clear_diag))
            }
        }
    }
}

@Composable
private fun WorkerRow(status: WorkerStatus) {
    ListItem(
        content = { Text(status.name) },
        supportingContent = { Text(workerText(LocalResources.current, status)) },
    )
}

internal fun workerText(res: Resources, status: WorkerStatus): String {
    val outcome = res.getString(
        when (status.lastOutcome) {
            WorkOutcome.SUCCESS -> R.string.settings_outcome_ok
            WorkOutcome.RETRY -> R.string.settings_outcome_retry
            WorkOutcome.FAILURE -> R.string.settings_outcome_failed
            null -> R.string.settings_outcome_not_run
        },
    )
    val run = res.getString(R.string.settings_last_run, time(res, status.lastRunMillis), outcome)
    val failure = status.lastFailureMillis ?: return run
    return res.getString(R.string.settings_last_failure, run, time(res, failure), status.lastError)
}

/** RES-05: what the standby bucket means for history. */
private fun bucketText(res: Resources, bucket: String?): String = when (bucket) {
    null -> res.getString(R.string.settings_bucket_unknown)
    "Rare", "Restricted" -> res.getString(R.string.settings_bucket_rare, bucket)
    else -> res.getString(R.string.settings_bucket_normal, bucket)
}

private fun time(res: Resources, millis: Long?): String = millis?.let {
    Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(TIME.withLocale(res.configuration.locales[0]))
} ?: res.getString(R.string.settings_never)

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
