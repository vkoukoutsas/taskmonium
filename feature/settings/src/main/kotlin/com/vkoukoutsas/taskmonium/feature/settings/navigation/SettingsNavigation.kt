package com.vkoukoutsas.taskmonium.feature.settings.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import com.vkoukoutsas.taskmonium.feature.settings.HiddenAppsScreen
import com.vkoukoutsas.taskmonium.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable
data object SettingsRoute

/** SET-04: not a tab, so the navigation bar is hidden there. */
@Serializable
data object HiddenAppsRoute

fun NavController.navigateToSettings(navOptions: NavOptions? = null) = navigate(SettingsRoute, navOptions)

fun NavController.navigateToHiddenApps() = navigate(HiddenAppsRoute)

fun NavGraphBuilder.settingsScreen(onHiddenAppsClick: () -> Unit) {
    composable<SettingsRoute> { SettingsScreen(onHiddenAppsClick = onHiddenAppsClick) }
}

fun NavGraphBuilder.hiddenAppsScreen(onBack: () -> Unit) {
    composable<HiddenAppsRoute> { HiddenAppsScreen(onBack = onBack) }
}
