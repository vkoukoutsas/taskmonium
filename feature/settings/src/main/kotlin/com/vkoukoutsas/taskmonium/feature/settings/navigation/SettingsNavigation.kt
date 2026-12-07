package com.vkoukoutsas.taskmonium.feature.settings.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.vkoukoutsas.taskmonium.feature.settings.DataBackupScreen
import com.vkoukoutsas.taskmonium.feature.settings.DiagnosticsScreen
import com.vkoukoutsas.taskmonium.feature.settings.HiddenAppsScreen
import com.vkoukoutsas.taskmonium.feature.settings.NotTrackedAppsScreen
import com.vkoukoutsas.taskmonium.feature.settings.SettingsNavigation
import com.vkoukoutsas.taskmonium.feature.settings.SettingsPage
import com.vkoukoutsas.taskmonium.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable
data object SettingsRoute

/** SET-04: not a tab, so the navigation bar is hidden there. */
@Serializable
data object HiddenAppsRoute

/** DNT-06: apps whose detail is not tracked. */
@Serializable
data object NotTrackedAppsRoute

/** D-2: backup, restore and the copies kept on this phone. */
@Serializable
data object DataBackupRoute

/** D-4: crashes, background jobs and exit reasons, shareable as text. */
@Serializable
data object DiagnosticsRoute

/** UX-19 A: one Settings subpage, by [SettingsPage] name. */
@Serializable
data class SettingsPageRoute(val page: String)

fun NavController.navigateToSettings(navOptions: NavOptions? = null) = navigate(SettingsRoute, navOptions)

fun NavController.navigateToHiddenApps() = navigate(HiddenAppsRoute)

fun NavController.navigateToNotTrackedApps() = navigate(NotTrackedAppsRoute)

fun NavController.navigateToDataBackup() = navigate(DataBackupRoute)

fun NavController.navigateToDiagnostics() = navigate(DiagnosticsRoute)

fun NavController.navigateToSettingsPage(page: SettingsPage) = navigate(SettingsPageRoute(page.name))

/**
 * The Settings tab and its subpages (UX-19 A). Subpages are not tabs, so the navigation bar is hidden there.
 */
@Suppress("LongParameterList")
fun NavGraphBuilder.settingsScreen(
    onHiddenAppsClick: () -> Unit,
    onDataBackupClick: () -> Unit = {},
    onDiagnosticsClick: () -> Unit = {},
    onPageClick: (SettingsPage) -> Unit = {},
    onBack: () -> Unit = {},
    onNotTrackedAppsClick: () -> Unit = {},
) {
    val navigation = SettingsNavigation(
        onPageClick = onPageClick,
        onHiddenAppsClick = onHiddenAppsClick,
        onDataBackupClick = onDataBackupClick,
        onDiagnosticsClick = onDiagnosticsClick,
        onBack = onBack,
        onNotTrackedAppsClick = onNotTrackedAppsClick,
    )
    composable<SettingsRoute> { SettingsScreen(navigation) }
    composable<SettingsPageRoute> { entry ->
        val page = SettingsPage.entries.firstOrNull { it.name == entry.toRoute<SettingsPageRoute>().page }
        SettingsScreen(navigation, page ?: SettingsPage.TRACKING)
    }
}

fun NavGraphBuilder.hiddenAppsScreen(onBack: () -> Unit) {
    composable<HiddenAppsRoute> { HiddenAppsScreen(onBack = onBack) }
}

fun NavGraphBuilder.notTrackedAppsScreen(onBack: () -> Unit) {
    composable<NotTrackedAppsRoute> { NotTrackedAppsScreen(onBack = onBack) }
}

fun NavGraphBuilder.dataBackupScreen(onBack: () -> Unit) {
    composable<DataBackupRoute> { DataBackupScreen(onBack = onBack) }
}

fun NavGraphBuilder.diagnosticsScreen(onBack: () -> Unit) {
    composable<DiagnosticsRoute> { DiagnosticsScreen(onBack = onBack) }
}
