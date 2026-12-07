package com.vkoukoutsas.taskmonium.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navOptions
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.feature.goals.navigation.GoalsRoute
import com.vkoukoutsas.taskmonium.feature.goals.navigation.navigateToAchievements
import com.vkoukoutsas.taskmonium.feature.today.navigation.TodayRoute
import com.vkoukoutsas.taskmonium.navigation.AppNavHost
import com.vkoukoutsas.taskmonium.navigation.TopLevelDestination

/**
 * Root composable: app scaffold (bottom navigation bar on phones, navigation rail on tablets/foldables)
 * + the NavHost. The bar is hidden on non-tab destinations (onboarding, details, the rule editor).
 * [openGoals] (from a notification tap) opens the Goals tab on that area; [onGoalsOpened] consumes it.
 */
@Composable
fun TaskmoniumApp(
    startWithOnboarding: Boolean,
    fitnessEnabled: Boolean = true,
    openGoals: TrackingDomain? = null,
    onGoalsOpened: () -> Unit = {},
    /** ACH-04: an achievement notification was tapped. */
    openAchievements: Boolean = false,
    onAchievementsOpened: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentTab = backStackEntry?.destination?.topLevelDestination()

    LaunchedEffect(openGoals) {
        if (openGoals != null && !startWithOnboarding) {
            navController.navigate(GoalsRoute(openGoals.name)) {
                popUpTo(TodayRoute) { saveState = false }
                launchSingleTop = true
            }
            onGoalsOpened()
        }
    }
    LaunchedEffect(openAchievements) {
        if (openAchievements && !startWithOnboarding) {
            navController.navigate(GoalsRoute()) {
                popUpTo(TodayRoute) { saveState = false }
                launchSingleTop = true
            }
            navController.navigateToAchievements(navOptions { launchSingleTop = true })
            onAchievementsOpened()
        }
    }

    val layoutType = if (currentTab != null) {
        NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfoV2())
    } else {
        NavigationSuiteType.None
    }

    NavigationSuiteScaffold(
        layoutType = layoutType,
        navigationSuiteItems = {
            TopLevelDestination.visible(fitnessEnabled).forEach { destination ->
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
    TopLevelDestination.entries.firstOrNull { tab -> tab.routeClasses.any { hasRoute(it) } }

/**
 * Standard tab switch: one copy of each tab on the stack, state saved/restored per tab, Back returns to Screen time.
 * Pops to TodayRoute (not the graph's start destination: that may be Onboarding, which is no longer on the stack).
 */
private fun NavHostController.navigateTo(destination: TopLevelDestination) {
    navigate(destination.route) {
        popUpTo(TodayRoute) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
