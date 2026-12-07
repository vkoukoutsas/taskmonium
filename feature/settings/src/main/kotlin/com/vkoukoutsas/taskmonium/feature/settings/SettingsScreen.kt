package com.vkoukoutsas.taskmonium.feature.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.designsystem.theme.UsageColors
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.UserPreferences
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import com.vkoukoutsas.taskmonium.core.ui.rememberHealthConnectPermissionRequest
import kotlinx.coroutines.launch

/** UX-19 A: the subpages of Settings. Data & backup, Diagnostics and Hidden apps have their own screens. */
enum class SettingsPage(val title: String) {
    TRACKING("Tracking"),
    NOTIFICATIONS("Notifications"),
    FITNESS("Fitness & Health Connect"),
    APPEARANCE("Appearance"),
    ABOUT("Privacy & about"),
    LICENSES("Open-source licenses"),
}

/** What the Settings pages open elsewhere. */
internal data class SettingsNavigation(
    val onPageClick: (SettingsPage) -> Unit = {},
    val onHiddenAppsClick: () -> Unit = {},
    val onDataBackupClick: () -> Unit = {},
    val onDiagnosticsClick: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onNotTrackedAppsClick: () -> Unit = {},
)

/** The Settings tab ([page] null) or one of its subpages; all share one [SettingsViewModel] state. */
@Composable
internal fun SettingsScreen(
    navigation: SettingsNavigation,
    page: SettingsPage? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleResumeEffect(Unit) {
        viewModel.onEvent(SettingsEvent.Resumed)
        onPauseOrDispose { }
    }
    val scope = rememberCoroutineScope()
    val request = rememberHealthConnectPermissionRequest { viewModel.onEvent(SettingsEvent.HealthPermissionsChanged) }
    SettingsContent(
        uiState = uiState,
        page = page,
        onEvent = viewModel::onEvent,
        actions = SettingsActions(
            navigation = navigation,
            onUsageAccessClick = { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
            onConnectHealth = { scope.launch { request(viewModel.healthPermissionsToRequest()) } },
        ),
    )
}

/** Navigation plus the actions that leave the app (Android settings, the Health Connect dialog). */
internal data class SettingsActions(
    val navigation: SettingsNavigation = SettingsNavigation(),
    val onUsageAccessClick: () -> Unit = {},
    val onConnectHealth: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsContent(
    uiState: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
    modifier: Modifier = Modifier,
    page: SettingsPage? = null,
    actions: SettingsActions = SettingsActions(),
) {
    // UX-33: the app bar scrolls away with the content and comes back on the first scroll up.
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(page?.title ?: "Settings") },
                navigationIcon = {
                    if (page != null) {
                        IconButton(onClick = actions.navigation.onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        when (uiState) {
            SettingsUiState.Loading -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            is SettingsUiState.Success -> when (page) {
                null -> Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
                    SettingsHome(uiState, actions)
                }

                // The licenses list scrolls by itself (lazy).
                SettingsPage.LICENSES -> LicensesPage(PaddingValues(), Modifier.padding(padding))

                else -> Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
                    SettingsPageContent(page, uiState, onEvent, actions)
                }
            }
        }
    }
}

/**
 * UX-19 A: the top level is a short list, one row per area with its state, instead of 25 rows of which most were
 * Health Connect plumbing.
 */
@Composable
private fun SettingsHome(state: SettingsUiState.Success, actions: SettingsActions) {
    val nav = actions.navigation
    UsageAccessRow(state, actions.onUsageAccessClick)
    NavigationRow("Tracking", trackingSummary(state)) { nav.onPageClick(SettingsPage.TRACKING) }
    NavigationRow("Notifications", "Limit alerts and reminders, per kind") {
        nav.onPageClick(SettingsPage.NOTIFICATIONS)
    }
    state.fitness?.let { fitness ->
        NavigationRow("Fitness & Health Connect", fitnessSummary(fitness)) { nav.onPageClick(SettingsPage.FITNESS) }
    }
    NavigationRow("Appearance", appearanceSummary(state.preferences)) { nav.onPageClick(SettingsPage.APPEARANCE) }
    HorizontalDivider()
    NavigationRow("Data & backup", "Back up your history and goals to a file, or restore one", nav.onDataBackupClick)
    NavigationRow(
        "Diagnostics",
        "Crashes and background jobs on this phone, to share if something goes wrong",
        nav.onDiagnosticsClick,
    )
    NavigationRow("Privacy & about", "Version ${state.appVersion} · privacy · feedback · licenses") {
        nav.onPageClick(SettingsPage.ABOUT)
    }
}

@Composable
internal fun UsageAccessRow(state: SettingsUiState.Success, onClick: () -> Unit) {
    ListItem(
        content = { Text("Usage access") },
        supportingContent = {
            Text(
                if (state.hasUsageAccess) {
                    "Allowed" + (state.lastRefreshedAt?.let { " · updated ${formatTimeOfDay(it)}" } ?: "")
                } else {
                    "Off: nothing is tracked. Tap to open Android settings."
                },
            )
        },
        leadingContent = {
            if (state.hasUsageAccess) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = UsageColors.OnTrack)
            } else {
                Icon(Icons.Filled.Error, contentDescription = null, tint = UsageColors.Exceeded)
            }
        },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
internal fun NavigationRow(title: String, supporting: String, onClick: () -> Unit) {
    ListItem(
        content = { Text(title) },
        supportingContent = { Text(supporting) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

internal fun trackingSummary(state: SettingsUiState.Success): String {
    val hidden = when (state.hiddenAppCount) {
        0 -> "No hidden apps"
        1 -> "1 hidden app"
        else -> "${state.hiddenAppCount} hidden apps"
    }
    val weeks = when (state.preferences.weekStart) {
        WeekStart.ISO -> "weeks start Monday"
        WeekStart.LOCALE -> "weeks follow your region"
    }
    return "$hidden · $weeks"
}

internal fun fitnessSummary(status: FitnessSyncStatus): String = when {
    !status.enabled -> "Off"
    status.connected -> "Connected" + (status.lastSyncAt?.let { " · updated ${formatTimeOfDay(it)}" } ?: "")
    status.disconnectedAt != null -> "Disconnected; imported data is kept"
    else -> "Not connected"
}

internal fun appearanceSummary(preferences: UserPreferences): String {
    val theme = when (preferences.themeMode) {
        ThemeMode.SYSTEM -> "Theme follows the system"
        ThemeMode.LIGHT -> "Light theme"
        ThemeMode.DARK -> "Dark theme"
    }
    return if (preferences.useDynamicColor) "$theme · wallpaper colors" else theme
}

@Preview
@Composable
private fun SettingsPreview() {
    TaskmoniumTheme {
        SettingsContent(
            uiState = SettingsUiState.Success(
                UserPreferences(),
                hasUsageAccess = true,
                lastRefreshedAt = 0,
                appVersion = "0.1.0-dev",
            ),
            onEvent = {},
        )
    }
}
