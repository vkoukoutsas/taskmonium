package com.vkoukoutsas.taskmonium.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
 * Root composable: app scaffold (floating icon-only bottom navigation on phones, navigation rail on tablets/foldables)
 * + the NavHost. Navigation chrome is hidden on non-tab destinations (onboarding, details, the rule editor).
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

    TaskmoniumAppScaffold(
        destinations = TopLevelDestination.visible(fitnessEnabled),
        currentTab = currentTab,
        onSelectTab = navController::navigateTo,
        snackbarHostState = snackbarHostState,
    ) {
        AppNavHost(navController = navController, startWithOnboarding = initialOnboarding)
    }
}

@Composable
internal fun TaskmoniumAppScaffold(
    destinations: List<TopLevelDestination>,
    currentTab: TopLevelDestination?,
    onSelectTab: (TopLevelDestination) -> Unit,
    snackbarHostState: SnackbarHostState,
    adaptiveLayoutType: NavigationSuiteType = NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(
        currentWindowAdaptiveInfoV2(),
    ),
    content: @Composable () -> Unit,
) {
    val isCompactTabBar = currentTab != null && adaptiveLayoutType == NavigationSuiteType.NavigationBar
    val scaffoldLayoutType = if (currentTab != null && !isCompactTabBar) {
        adaptiveLayoutType
    } else {
        NavigationSuiteType.None
    }

    NavigationSuiteScaffold(
        layoutType = scaffoldLayoutType,
        navigationSuiteItems = {
            destinations.forEach { destination ->
                val selected = destination == currentTab
                item(
                    selected = selected,
                    onClick = { if (!selected) onSelectTab(destination) },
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
            content()
            if (isCompactTabBar) {
                FloatingIconNavigationBar(
                    destinations = destinations,
                    currentTab = currentTab,
                    onSelectTab = onSelectTab,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding(),
                )
            }
            SnackbarHost(
                snackbarHostState,
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(bottom = if (isCompactTabBar) COMPACT_BAR_SNACKBAR_CLEARANCE else 0.dp),
            )
        }
    }
}

@Composable
internal fun FloatingIconNavigationBar(
    destinations: List<TopLevelDestination>,
    currentTab: TopLevelDestination?,
    onSelectTab: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = COMPACT_BAR_HORIZONTAL_PADDING,
                vertical = COMPACT_BAR_VERTICAL_PADDING,
            )
            .selectableGroup(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        destinations.forEach { destination ->
            val selected = destination == currentTab
            FloatingIconTab(
                destination = destination,
                selected = selected,
                onClick = { if (!selected) onSelectTab(destination) },
            )
        }
    }
}

@Composable
private fun FloatingIconTab(destination: TopLevelDestination, selected: Boolean, onClick: () -> Unit) {
    val label = stringResource(destination.labelRes)
    val surfaceColor = MaterialTheme.colorScheme.surface
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = TAB_TOUCH_TARGET_MIN_WIDTH, minHeight = TAB_TOUCH_TARGET_MIN_HEIGHT)
            .semantics { contentDescription = label }
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = TAB_RIPPLE_RADIUS),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(width = TAB_PILL_WIDTH, height = TAB_PILL_HEIGHT)
                    .background(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = destination.selectedIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(TAB_SCRIM_DIAMETER)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                0.0f to surfaceColor.copy(alpha = UNSELECTED_SCRIM_CENTER_ALPHA),
                                UNSELECTED_SCRIM_MID_STOP to surfaceColor.copy(alpha = UNSELECTED_SCRIM_MID_ALPHA),
                                1.0f to Color.Transparent,
                            ),
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = destination.unselectedIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private val COMPACT_BAR_VERTICAL_PADDING = 12.dp
private val COMPACT_BAR_HORIZONTAL_PADDING = 16.dp
private val COMPACT_BAR_SNACKBAR_CLEARANCE = 76.dp
private val TAB_TOUCH_TARGET_MIN_WIDTH = 64.dp
private val TAB_TOUCH_TARGET_MIN_HEIGHT = 48.dp
private val TAB_PILL_WIDTH = 64.dp
private val TAB_PILL_HEIGHT = 32.dp
private val TAB_SCRIM_DIAMETER = 48.dp
private val TAB_RIPPLE_RADIUS = 28.dp
private const val UNSELECTED_SCRIM_CENTER_ALPHA = 0.86f
private const val UNSELECTED_SCRIM_MID_ALPHA = 0.68f
private const val UNSELECTED_SCRIM_MID_STOP = 0.55f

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
