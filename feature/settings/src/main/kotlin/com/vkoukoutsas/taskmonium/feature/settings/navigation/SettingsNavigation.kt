@file:Suppress("TooManyFunctions") // one route and navigator per settings screen

package com.vkoukoutsas.taskmonium.feature.settings.navigation

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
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
import com.vkoukoutsas.taskmonium.feature.settings.SettingsViewModel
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
    navController: NavController? = null,
) {
    val navigation = SettingsNavigation(
        onPageClick = onPageClick,
        onHiddenAppsClick = onHiddenAppsClick,
        onDataBackupClick = onDataBackupClick,
        onDiagnosticsClick = onDiagnosticsClick,
        onBack = onBack,
        onNotTrackedAppsClick = onNotTrackedAppsClick,
    )
    composable<SettingsRoute> { entry ->
        SettingsScreen(navigation, viewModel = sharedSettingsViewModel(entry, navController))
    }
    composable<SettingsPageRoute> { entry ->
        val page = SettingsPage.entries.firstOrNull { it.name == entry.toRoute<SettingsPageRoute>().page }
        SettingsScreen(
            navigation = navigation,
            page = page ?: SettingsPage.TRACKING,
            viewModel = sharedSettingsViewModel(entry, navController),
        )
    }
}

@Composable
private fun sharedSettingsViewModel(entry: NavBackStackEntry, navController: NavController?): SettingsViewModel {
    val context = LocalContext.current
    val owner = remember(entry, navController, context) {
        sharedSettingsViewModelOwner(entry, navController, context.findComponentActivity())
    }
    return hiltViewModel(owner)
}

internal fun sharedSettingsViewModelOwner(
    entry: ViewModelStoreOwner,
    navController: NavController?,
    activity: ViewModelStoreOwner?,
): ViewModelStoreOwner = navController?.let {
    runCatching { it.getBackStackEntry<SettingsRoute>() }.getOrNull()
} ?: activity ?: entry

private tailrec fun Context.findComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findComponentActivity()
    else -> null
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
