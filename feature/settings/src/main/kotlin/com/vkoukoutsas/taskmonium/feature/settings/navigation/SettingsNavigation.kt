package com.vkoukoutsas.taskmonium.feature.settings.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import com.vkoukoutsas.taskmonium.feature.settings.DataBackupScreen
import com.vkoukoutsas.taskmonium.feature.settings.DiagnosticsScreen
import com.vkoukoutsas.taskmonium.feature.settings.HiddenAppsScreen
import com.vkoukoutsas.taskmonium.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable
data object SettingsRoute

/** SET-04: not a tab, so the navigation bar is hidden there. */
@Serializable
data object HiddenAppsRoute

/** D-2: backup, restore and the copies kept on this phone. */
@Serializable
data object DataBackupRoute

/** D-4: crashes, background jobs and exit reasons, shareable as text. */
@Serializable
data object DiagnosticsRoute

fun NavController.navigateToSettings(navOptions: NavOptions? = null) = navigate(SettingsRoute, navOptions)

fun NavController.navigateToHiddenApps() = navigate(HiddenAppsRoute)

fun NavController.navigateToDataBackup() = navigate(DataBackupRoute)

fun NavController.navigateToDiagnostics() = navigate(DiagnosticsRoute)

fun NavGraphBuilder.settingsScreen(
    onHiddenAppsClick: () -> Unit,
    onDataBackupClick: () -> Unit = {},
    onDiagnosticsClick: () -> Unit = {},
) {
    composable<SettingsRoute> {
        SettingsScreen(
            onHiddenAppsClick = onHiddenAppsClick,
            onDataBackupClick = onDataBackupClick,
            onDiagnosticsClick = onDiagnosticsClick,
        )
    }
}

fun NavGraphBuilder.hiddenAppsScreen(onBack: () -> Unit) {
    composable<HiddenAppsRoute> { HiddenAppsScreen(onBack = onBack) }
}

fun NavGraphBuilder.dataBackupScreen(onBack: () -> Unit) {
    composable<DataBackupRoute> { DataBackupScreen(onBack = onBack) }
}

fun NavGraphBuilder.diagnosticsScreen(onBack: () -> Unit) {
    composable<DiagnosticsRoute> { DiagnosticsScreen(onBack = onBack) }
}
