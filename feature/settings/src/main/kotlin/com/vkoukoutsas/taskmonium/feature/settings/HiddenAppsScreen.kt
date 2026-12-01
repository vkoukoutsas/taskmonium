package com.vkoukoutsas.taskmonium.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.ui.AppIcon

@Composable
internal fun HiddenAppsScreen(onBack: () -> Unit, viewModel: HiddenAppsViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            val result = snackbar.showSnackbar(message.text, actionLabel = "Undo", withDismissAction = true)
            if (result == SnackbarResult.ActionPerformed) viewModel.onEvent(message.undo)
        }
    }
    HiddenAppsContent(uiState, viewModel::onEvent, onBack, snackbar = snackbar)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HiddenAppsContent(
    uiState: HiddenAppsUiState,
    onEvent: (HiddenAppsEvent) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Hidden apps") },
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
            HiddenAppsUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }

            is HiddenAppsUiState.Success -> if (uiState.isEmpty) {
                EmptyState(
                    icon = Icons.Outlined.VisibilityOff,
                    title = "No hidden apps",
                    body = "Hide an app from its detail screen to leave it out of totals. Its history is kept.",
                    modifier = Modifier.padding(padding),
                )
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                    item {
                        Text(
                            "Hidden apps are left out of totals and lists. Their history is kept: showing an app " +
                                "again brings back all of it.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    section("Hidden by you", uiState.hiddenByYou) { app ->
                        AppRow(app, reason = null, actionLabel = "Show") { onEvent(HiddenAppsEvent.Show(app)) }
                    }
                    section("Hidden by default", uiState.hiddenByDefault) { app ->
                        AppRow(app, reason = "Launcher or system component", actionLabel = "Show") {
                            onEvent(HiddenAppsEvent.Show(app))
                        }
                    }
                    section("Shown by you", uiState.shownByYou) { app ->
                        AppRow(app, reason = "Hidden by default", actionLabel = "Hide again") {
                            onEvent(HiddenAppsEvent.ResetToDefault(app))
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.section(title: String, apps: List<TrackedApp>, row: @Composable (TrackedApp) -> Unit) {
    if (apps.isEmpty()) return
    item(key = "header-$title") {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
    items(apps, key = { "$title-${it.packageName}" }) { Box(Modifier.animateItem()) { row(it) } }
}

@Composable
private fun AppRow(app: TrackedApp, reason: String?, actionLabel: String, onAction: () -> Unit) {
    // The package name tells apart look-alike system components (e.g. "Key Chain").
    val details = listOfNotNull(app.packageName, reason, "Not installed".takeUnless { app.isInstalled })
    ListItem(
        content = { Text(app.label) },
        supportingContent = { Text(details.joinToString(" · ")) },
        leadingContent = { AppIcon(packageName = app.packageName, modifier = Modifier.padding(4.dp)) },
        trailingContent = { TextButton(onClick = onAction) { Text(actionLabel) } },
    )
}

@Preview
@Composable
private fun HiddenAppsPreview() {
    TaskmoniumTheme {
        HiddenAppsContent(
            uiState = HiddenAppsUiState.Success(
                hiddenByYou = listOf(TrackedApp("com.example.game", "Game", isExcluded = true, hasUserChoice = true)),
                hiddenByDefault = listOf(
                    TrackedApp("com.android.keychain", "Key Chain", isExcluded = true, isExcludedByDefault = true),
                ),
                shownByYou = emptyList(),
            ),
            onEvent = {},
            onBack = {},
        )
    }
}
