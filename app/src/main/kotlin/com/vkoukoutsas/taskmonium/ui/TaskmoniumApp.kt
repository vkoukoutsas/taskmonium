package com.vkoukoutsas.taskmonium.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navOptions
import com.vkoukoutsas.taskmonium.core.common.message.AppMessage
import com.vkoukoutsas.taskmonium.core.common.message.AppMessageAction
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.feature.goals.navigation.GoalsRoute
import com.vkoukoutsas.taskmonium.feature.goals.navigation.navigateToAchievements
import com.vkoukoutsas.taskmonium.feature.onboarding.navigation.OnboardingRoute
import com.vkoukoutsas.taskmonium.feature.today.navigation.TodayRoute
import com.vkoukoutsas.taskmonium.navigation.AppNavHost
import com.vkoukoutsas.taskmonium.navigation.TopLevelDestination
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Root composable: app scaffold (bottom navigation bar on phones, navigation rail on tablets/foldables)
 * + the NavHost. The bar is hidden on non-tab destinations (onboarding, details, the rule editor).
 * [openGoals] (from a notification tap) opens the Goals tab on that area; [onGoalsOpened] consumes it.
 */
@Composable
fun TaskmoniumApp(
    startWithOnboarding: Boolean,
    fitnessEnabled: Boolean = true,
    showOnboarding: Boolean = startWithOnboarding,
    openGoals: TrackingDomain? = null,
    onGoalsOpened: () -> Unit = {},
    /** ACH-04: an achievement notification was tapped. */
    openAchievements: Boolean = false,
    onAchievementsOpened: () -> Unit = {},
    /** UI-03: app-wide messages, shown in a snackbar over any screen; [onMessageAction] runs a message's button. */
    messages: Flow<AppMessage> = emptyFlow(),
    onMessageAction: (AppMessageAction) -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val res = LocalResources.current
    LaunchedEffect(messages) {
        messages.collect { message ->
            val result = snackbarHostState.showSnackbar(
                message = res.getString(message.text),
                actionLabel = message.actionLabel?.let(res::getString),
                withDismissAction = message.actionLabel == null,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) message.action?.let(onMessageAction)
        }
    }
    val initialOnboarding = rememberSaveable { startWithOnboarding }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentTab = backStackEntry?.destination?.topLevelDestination()
    val inOnboarding = showOnboarding ||
        backStackEntry == null ||
        backStackEntry?.destination?.hasRoute<OnboardingRoute>() == true

    LaunchedEffect(openGoals, inOnboarding) {
        if (openGoals != null && !inOnboarding) {
            navController.navigate(GoalsRoute(openGoals.name)) {
                popUpTo(TodayRoute) { saveState = false }
                launchSingleTop = true
            }
            onGoalsOpened()
        }
    }
    LaunchedEffect(openAchievements, inOnboarding) {
        if (openAchievements && !inOnboarding) {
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
        Box(Modifier.fillMaxSize()) {
            AppNavHost(navController = navController, startWithOnboarding = initialOnboarding)
            SnackbarHost(
                snackbarHostState,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding(),
            )
        }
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
