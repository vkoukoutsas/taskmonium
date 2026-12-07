@file:Suppress("TooManyFunctions") // one small composable per section

package com.vkoukoutsas.taskmonium.feature.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.net.toUri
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
import com.vkoukoutsas.taskmonium.core.ui.R as UiR

/** UX-19 A: the subpages of Settings. Data & backup, Diagnostics and Hidden apps have their own screens. */
enum class SettingsPage(@StringRes val title: Int) {
    TRACKING(R.string.settings_tracking),
    NOTIFICATIONS(R.string.settings_notifications),
    FITNESS(R.string.settings_fitness),
    APPEARANCE(R.string.settings_appearance),
    ABOUT(R.string.settings_about),
    LICENSES(R.string.settings_licenses),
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
            onUsageAccessClick = { context.openUsageAccessSettings() },
            onConnectHealth = { scope.launch { request(viewModel.healthPermissionsToRequest()) } },
        ),
    )
}

internal fun Context.tryStartActivity(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
}

internal fun Context.startActivityOrNotify(intent: Intent): Boolean {
    if (tryStartActivity(intent)) return true
    Toast.makeText(this, UiR.string.ui_no_app_can_open, Toast.LENGTH_SHORT).show()
    return false
}

internal fun Context.openUsageAccessSettings(): Boolean {
    val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, "package:$packageName".toUri())
    return tryStartActivity(direct) || startActivityOrNotify(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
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
                title = { Text(stringResource(page?.title ?: R.string.settings_title)) },
                navigationIcon = {
                    if (page != null) {
                        IconButton(onClick = actions.navigation.onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.settings_back),
                            )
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
    val res = LocalResources.current
    UsageAccessRow(state, actions.onUsageAccessClick)
    PageRow(SettingsPage.TRACKING, trackingSummary(res, state), nav)
    PageRow(SettingsPage.NOTIFICATIONS, stringResource(R.string.settings_notifications_summary), nav)
    state.fitness?.let { fitness -> PageRow(SettingsPage.FITNESS, fitnessSummary(res, fitness), nav) }
    PageRow(SettingsPage.APPEARANCE, appearanceSummary(res, state.preferences), nav)
    HorizontalDivider()
    NavigationRow(
        stringResource(R.string.settings_data_backup),
        stringResource(R.string.settings_data_backup_summary),
        nav.onDataBackupClick,
    )
    NavigationRow(
        stringResource(R.string.settings_diagnostics),
        stringResource(R.string.settings_diagnostics_summary),
        nav.onDiagnosticsClick,
    )
    PageRow(SettingsPage.ABOUT, stringResource(R.string.settings_about_summary, state.appVersion), nav)
}

@Composable
private fun PageRow(page: SettingsPage, supporting: String, nav: SettingsNavigation) {
    NavigationRow(stringResource(page.title), supporting) { nav.onPageClick(page) }
}

@Composable
internal fun UsageAccessRow(state: SettingsUiState.Success, onClick: () -> Unit) {
    ListItem(
        content = { Text(stringResource(R.string.settings_usage_access)) },
        supportingContent = {
            val last = state.lastRefreshedAt
            Text(
                when {
                    !state.hasUsageAccess -> stringResource(R.string.settings_usage_access_off)
                    last == null -> stringResource(R.string.settings_allowed)
                    else -> stringResource(R.string.settings_allowed_updated, formatTimeOfDay(last))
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

internal fun trackingSummary(res: Resources, state: SettingsUiState.Success): String {
    val count = state.hiddenAppCount
    val hidden = if (count == 0) {
        res.getString(R.string.settings_no_hidden_apps)
    } else {
        res.getQuantityString(R.plurals.settings_hidden_apps, count, count)
    }
    val weeks = when (state.preferences.weekStart) {
        WeekStart.ISO -> res.getString(R.string.settings_weeks_monday)
        WeekStart.LOCALE -> res.getString(R.string.settings_weeks_region)
    }
    return "$hidden · $weeks"
}

internal fun fitnessSummary(res: Resources, status: FitnessSyncStatus): String {
    val last = status.lastSyncAt
    return when {
        !status.enabled -> res.getString(R.string.settings_fitness_off)
        status.connected && last != null -> res.getString(R.string.settings_connected_updated, formatTimeOfDay(last))
        status.connected -> res.getString(R.string.settings_connected)
        status.disconnectedAt != null -> res.getString(R.string.settings_disconnected)
        else -> res.getString(R.string.settings_not_connected)
    }
}

internal fun appearanceSummary(res: Resources, preferences: UserPreferences): String {
    val theme = res.getString(
        when (preferences.themeMode) {
            ThemeMode.SYSTEM -> R.string.settings_theme_system
            ThemeMode.LIGHT -> R.string.settings_theme_light
            ThemeMode.DARK -> R.string.settings_theme_dark
        },
    )
    return if (preferences.useDynamicColor) res.getString(R.string.settings_wallpaper_colors, theme) else theme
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
