package com.vkoukoutsas.taskmonium.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.model.TrackingMode
import com.vkoukoutsas.taskmonium.core.model.TrackingPolicy
import com.vkoukoutsas.taskmonium.core.ui.AppIcon
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun NotTrackedAppsScreen(onBack: () -> Unit, viewModel: NotTrackedAppsViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it, withDismissAction = true) } }
    NotTrackedAppsContent(uiState, viewModel::onEvent, onBack, snackbar)
}

/** DNT-06: not the same as Hidden apps, which keeps all detail. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotTrackedAppsContent(
    uiState: NotTrackedAppsUiState,
    onEvent: (NotTrackedAppsEvent) -> Unit,
    onBack: () -> Unit,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    var confirmErase by remember { mutableStateOf<TrackingPolicy?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Not tracked apps") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        when (uiState) {
            NotTrackedAppsUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }

            is NotTrackedAppsUiState.Success -> if (uiState.apps.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.Block,
                    title = "Every app is tracked",
                    body = "To stop tracking an app, open it and choose Stop tracking from the menu.",
                    modifier = Modifier.padding(padding),
                )
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                    item {
                        Text(
                            NOT_TRACKED_INTRO,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    items(uiState.apps, key = { it.packageName }) { app ->
                        PolicyRow(app, onEvent, onErase = { confirmErase = app })
                    }
                }
            }
        }
    }
    confirmErase?.let { app ->
        AlertDialog(
            onDismissRequest = { confirmErase = null },
            title = { Text("Erase ${app.displayName}'s daily totals?") },
            text = { Text(ERASE_CONFIRM_TEXT) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmErase = null
                        onEvent(NotTrackedAppsEvent.EraseAndExclude(app))
                    },
                ) { Text("Erase") }
            },
            dismissButton = { TextButton(onClick = { confirmErase = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PolicyRow(app: TrackingPolicy, onEvent: (NotTrackedAppsEvent) -> Unit, onErase: () -> Unit) {
    ListItem(
        content = { Text(app.displayName) },
        supportingContent = { Text(policyText(app)) },
        leadingContent = { AppIcon(packageName = app.packageName, modifier = Modifier.padding(4.dp)) },
        trailingContent = {
            Row {
                if (app.mode == TrackingMode.DAILY_TOTALS) TextButton(onClick = onErase) { Text("Erase") }
                TextButton(onClick = { onEvent(NotTrackedAppsEvent.TrackAgain(app)) }) { Text("Track again") }
            }
        },
    )
}

/** "Daily totals kept · since 7 Dec 2026"; the package is added when the app is not installed. */
internal fun policyText(app: TrackingPolicy, zone: ZoneId = ZoneId.systemDefault()): String {
    val mode = when (app.mode) {
        TrackingMode.DAILY_TOTALS -> "Daily totals kept"
        TrackingMode.EXCLUDE -> "Nothing stored"
        TrackingMode.TRACKED -> "Tracked"
    }
    val since = Instant.ofEpochMilli(app.effectiveMs).atZone(zone).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    val notInstalled = if (app.label == null) " · not installed" else ""
    return "$mode · since $since$notInstalled"
}

internal const val NOT_TRACKED_INTRO =
    "Taskmonium stores no sessions, opens or category for these apps. Daily totals, where kept, are shown under " +
        "Other. Tracking again starts now: earlier detail does not come back."

internal const val ERASE_CONFIRM_TEXT =
    "The time per day kept for this app is deleted from this phone and nothing more is stored until you track it " +
        "again. Exports you made earlier and backups are not changed."
