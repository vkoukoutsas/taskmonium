package com.vkoukoutsas.taskmonium.feature.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.designsystem.component.SwitchListItem
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.designsystem.theme.UsageColors
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.UserPreferences
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import com.vkoukoutsas.taskmonium.core.ui.rememberHealthConnectPermissionRequest
import kotlinx.coroutines.launch

@Composable
internal fun SettingsScreen(
    onHiddenAppsClick: () -> Unit,
    onDataBackupClick: () -> Unit = {},
    onDiagnosticsClick: () -> Unit = {},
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
        onEvent = viewModel::onEvent,
        onUsageAccessClick = { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
        onHiddenAppsClick = onHiddenAppsClick,
        onConnectHealth = { scope.launch { request(viewModel.healthPermissionsToRequest()) } },
        onDataBackupClick = onDataBackupClick,
        onDiagnosticsClick = onDiagnosticsClick,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsContent(
    uiState: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
    onUsageAccessClick: () -> Unit,
    onHiddenAppsClick: () -> Unit,
    modifier: Modifier = Modifier,
    onConnectHealth: () -> Unit = {},
    onDataBackupClick: () -> Unit = {},
    onDiagnosticsClick: () -> Unit = {},
) {
    // UX-33: the app bar scrolls away with the content and comes back on the first scroll up.
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = { TopAppBar(title = { Text("Settings") }, scrollBehavior = scrollBehavior) },
    ) { padding ->
        when (uiState) {
            SettingsUiState.Loading -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            is SettingsUiState.Success -> SettingsList(
                uiState,
                onEvent,
                onUsageAccessClick,
                onHiddenAppsClick,
                onConnectHealth,
                Modifier.padding(padding),
                onDataBackupClick = onDataBackupClick,
                onDiagnosticsClick = onDiagnosticsClick,
            )
        }
    }
}

@Composable
private fun SettingsList(
    state: SettingsUiState.Success,
    onEvent: (SettingsEvent) -> Unit,
    onUsageAccessClick: () -> Unit,
    onHiddenAppsClick: () -> Unit,
    onConnectHealth: () -> Unit,
    modifier: Modifier = Modifier,
    onDataBackupClick: () -> Unit = {},
    onDiagnosticsClick: () -> Unit = {},
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        SectionHeader("Tracking")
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
            modifier = Modifier.clickable(onClick = onUsageAccessClick),
        )
        HiddenAppsRow(state.hiddenAppCount, onHiddenAppsClick)
        // TODO(SET-05): day starts at (e.g. 04:00 for night owls).
        ListItem(
            content = { Text("Weeks") },
            supportingContent = {
                Text(
                    when (state.preferences.weekStart) {
                        WeekStart.ISO -> "Start on Monday, ISO 8601 week numbers"
                        WeekStart.LOCALE -> "First day and week numbers follow your language and region"
                    },
                )
            },
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            WeekStart.entries.forEachIndexed { index, weekStart ->
                SegmentedButton(
                    selected = state.preferences.weekStart == weekStart,
                    onClick = { onEvent(SettingsEvent.SetWeekStart(weekStart)) },
                    shape = SegmentedButtonDefaults.itemShape(index, WeekStart.entries.size),
                ) {
                    Text(
                        when (weekStart) {
                            WeekStart.ISO -> "ISO (Monday)"
                            WeekStart.LOCALE -> "Follow my locale"
                        },
                    )
                }
            }
        }

        HorizontalDivider()
        SectionHeader("Health Connect")
        state.fitness?.let {
            HealthConnectSection(it, state.preferences.celebrateFitnessGoals, onEvent, onConnectHealth)
        }

        HorizontalDivider()
        SectionHeader("Data")
        NavigationRow(
            title = "Data & backup",
            supporting = "Back up your history and goals to a file, or restore one",
            onClick = onDataBackupClick,
        )
        NavigationRow(
            title = "Diagnostics",
            supporting = "Crashes and background jobs on this phone, to share if something goes wrong",
            onClick = onDiagnosticsClick,
        )

        HorizontalDivider()
        SectionHeader("Appearance")
        ListItem(content = { Text("Theme") })
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            ThemeMode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = state.preferences.themeMode == mode,
                    onClick = { onEvent(SettingsEvent.SetThemeMode(mode)) },
                    shape = SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size),
                ) {
                    Text(
                        when (mode) {
                            ThemeMode.SYSTEM -> "System"
                            ThemeMode.LIGHT -> "Light"
                            ThemeMode.DARK -> "Dark"
                        },
                    )
                }
            }
        }
        SwitchListItem(
            title = "Dynamic color",
            supportingText = "Use colors from your wallpaper",
            checked = state.preferences.useDynamicColor,
            onCheckedChange = { onEvent(SettingsEvent.SetDynamicColor(it)) },
        )

        HorizontalDivider()
        SectionHeader("Privacy")
        ListItem(
            content = { Text("Usage is processed on this phone") },
            supportingContent = {
                Text(
                    "Taskmonium has no account, no server and no internet permission. Steps and activities are " +
                        "only read from Health Connect, never changed there. Android may back up your usage and " +
                        "fitness history and settings to your Google account, or transfer them to a new phone, " +
                        "depending on your device's backup settings. Backups you make under Data & backup go " +
                        "only where you save them.",
                )
            },
        )

        HorizontalDivider()
        SectionHeader("About")
        ListItem(content = { Text("Version") }, supportingContent = { Text(state.appVersion) })
    }
}

@Composable
private fun NavigationRow(title: String, supporting: String, onClick: () -> Unit) {
    ListItem(
        content = { Text(title) },
        supportingContent = { Text(supporting) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** SET-04 entry point: how many apps are left out of totals, tap to review. */
@Composable
private fun HiddenAppsRow(count: Int, onClick: () -> Unit) {
    ListItem(
        content = { Text("Hidden apps") },
        supportingContent = {
            Text(
                when (count) {
                    0 -> "None. Hide an app from its detail screen."
                    1 -> "1 app left out of totals · tap to review"
                    else -> "$count apps left out of totals · tap to review"
                },
            )
        },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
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
            onUsageAccessClick = {},
            onHiddenAppsClick = {},
        )
    }
}
