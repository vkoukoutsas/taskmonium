package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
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
    val res = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.showSnackbar(notTrackedMessageText(res, it), withDismissAction = true) }
    }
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
    var confirmErasePkg by rememberSaveable { mutableStateOf<String?>(null) }
    val confirmErase = confirmErasePkg?.let { pkg ->
        (uiState as? NotTrackedAppsUiState.Success)?.apps?.firstOrNull { it.packageName == pkg }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_not_tracked_apps)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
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
                    title = stringResource(R.string.settings_every_app_tracked),
                    body = stringResource(R.string.settings_every_app_tracked_body),
                    modifier = Modifier.padding(padding),
                )
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                    item {
                        Text(
                            stringResource(R.string.settings_not_tracked_intro),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    items(uiState.apps, key = { it.packageName }) { app ->
                        PolicyRow(app, onEvent, onErase = { confirmErasePkg = app.packageName })
                    }
                }
            }
        }
    }
    confirmErase?.let { app ->
        AlertDialog(
            onDismissRequest = { confirmErasePkg = null },
            title = { Text(stringResource(R.string.settings_erase_title, app.displayName)) },
            text = { Text(stringResource(R.string.settings_erase_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmErasePkg = null
                        onEvent(NotTrackedAppsEvent.EraseAndExclude(app))
                    },
                ) { Text(stringResource(R.string.settings_erase)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmErasePkg = null }) { Text(stringResource(R.string.settings_cancel)) }
            },
        )
    }
}

@Composable
private fun PolicyRow(app: TrackingPolicy, onEvent: (NotTrackedAppsEvent) -> Unit, onErase: () -> Unit) {
    ListItem(
        content = { Text(app.displayName) },
        supportingContent = { Text(policyText(LocalResources.current, app)) },
        leadingContent = { AppIcon(packageName = app.packageName, modifier = Modifier.padding(4.dp)) },
        trailingContent = {
            Row {
                if (app.mode == TrackingMode.DAILY_TOTALS) {
                    TextButton(onClick = onErase) { Text(stringResource(R.string.settings_erase)) }
                }
                TextButton(onClick = { onEvent(NotTrackedAppsEvent.TrackAgain(app)) }) {
                    Text(stringResource(R.string.settings_track_again))
                }
            }
        },
    )
}

/** "Daily totals kept · since 7 Dec 2026"; "not installed" is added when the app is gone. */
internal fun policyText(res: Resources, app: TrackingPolicy, zone: ZoneId = ZoneId.systemDefault()): String {
    val mode = res.getString(
        when (app.mode) {
            TrackingMode.DAILY_TOTALS -> R.string.settings_mode_daily_totals
            TrackingMode.EXCLUDE -> R.string.settings_mode_exclude
            TrackingMode.TRACKED -> R.string.settings_mode_tracked
        },
    )
    val since = Instant.ofEpochMilli(app.effectiveMs).atZone(zone).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(res.configuration.locales[0]))
    val id = if (app.label == null) R.string.settings_policy_not_installed else R.string.settings_policy
    return res.getString(id, mode, since)
}

internal fun notTrackedMessageText(res: Resources, message: NotTrackedMessage): String = res.getString(
    when (message.kind) {
        NotTrackedMessage.Kind.FAILED -> R.string.settings_msg_change_failed
        NotTrackedMessage.Kind.TRACKED_AGAIN -> R.string.settings_msg_tracked_again
        NotTrackedMessage.Kind.ERASED -> R.string.settings_msg_erased
    },
    message.appName,
)
