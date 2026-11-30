package com.vkoukoutsas.taskmonium.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vkoukoutsas.taskmonium.feature.today.navigation.TodayRoute
import com.vkoukoutsas.taskmonium.navigation.AppNavHost
import com.vkoukoutsas.taskmonium.navigation.TopLevelDestination

/**
 * Root composable: app scaffold (bottom navigation bar on phones, navigation rail on tablets/foldables)
 * + the NavHost. The bar is hidden on non-tab destinations (onboarding, app detail).
 */
@Composable
fun TaskmoniumApp(startWithOnboarding: Boolean) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentTab = backStackEntry?.destination?.topLevelDestination()

    val layoutType = if (currentTab != null) {
        NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfoV2())
    } else {
        NavigationSuiteType.None
    }

    NavigationSuiteScaffold(
        layoutType = layoutType,
        navigationSuiteItems = {
            TopLevelDestination.entries.forEach { destination ->
                val selected = destination == currentTab
                item(
                    selected = selected,
                    onClick = { if (!selected) navController.navigateTo(destination) },
                    icon = {
                        Icon(
                            imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                            contentDescription = null, // the label is announced
                        )
                    },
                    label = { Text(stringResource(destination.labelRes)) },
                )
            }
        },
    ) {
        AppNavHost(navController = navController, startWithOnboarding = startWithOnboarding)
    }
}

private fun NavDestination.topLevelDestination(): TopLevelDestination? =
    TopLevelDestination.entries.firstOrNull { hasRoute(it.routeClass) }

/**
 * Standard tab switch: one copy of each tab on the stack, state saved/restored per tab, Back returns to Today.
 * Pops to TodayRoute (not the graph's start destination: that may be Onboarding, which is no longer on the stack).
 */
private fun NavHostController.navigateTo(destination: TopLevelDestination) {
    navigate(destination.route) {
        popUpTo(TodayRoute) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
