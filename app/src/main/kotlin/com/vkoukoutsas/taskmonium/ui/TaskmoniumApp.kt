package com.vkoukoutsas.taskmonium.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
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
import kotlin.math.abs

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
        val currentDestinations by rememberUpdatedState(destinations)
        val activeTab by rememberUpdatedState(currentTab)
        val selectTab by rememberUpdatedState(onSelectTab)
        val layoutDirection by rememberUpdatedState(LocalLayoutDirection.current)
        val swipeModifier = if (isCompactTabBar) {
            Modifier.pointerInput(Unit) {
                detectHorizontalTabSwipe { totalDx ->
                    val tab = activeTab ?: return@detectHorizontalTabSwipe
                    val tabs = currentDestinations
                    val index = tabs.indexOf(tab)
                    if (index < 0) return@detectHorizontalTabSwipe
                    // Standard pager direction: in LTR, swipe left (dx < 0) goes to next tab; reversed in RTL.
                    val isRtl = layoutDirection == LayoutDirection.Rtl
                    val step = if ((totalDx < 0f) xor isRtl) 1 else -1
                    tabs.getOrNull(index + step)?.let(selectTab)
                }
            }
        } else {
            Modifier
        }
        Box(Modifier.fillMaxSize().then(swipeModifier)) {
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
private val EDGE_BACK_EXCLUSION = 32.dp
private val TAB_SWIPE_DISTANCE_THRESHOLD = 72.dp
private val TAB_SWIPE_FLING_DISTANCE_THRESHOLD = 36.dp
private val TAB_SWIPE_FLING_VELOCITY_THRESHOLD = 400.dp
private const val HORIZONTAL_DOMINANCE_RATIO = 1.5f

/**
 * UI-04: detects horizontal tab-switch swipes after children have handled their `Main` pass, ignoring gestures
 * starting inside screen edge-back zones, gestures consumed by horizontally interactive children, and vertical scrolls.
 */
private suspend fun PointerInputScope.detectHorizontalTabSwipe(onSwipe: (Float) -> Unit) {
    val edgeExclusionPx = EDGE_BACK_EXCLUSION.toPx()
    val thresholds = SwipeThresholds(
        distancePx = TAB_SWIPE_DISTANCE_THRESHOLD.toPx(),
        flingDistancePx = TAB_SWIPE_FLING_DISTANCE_THRESHOLD.toPx(),
        flingVelocityPx = TAB_SWIPE_FLING_VELOCITY_THRESHOLD.toPx(),
    )
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
        if (!down.isEligibleSwipeStart(size.width, edgeExclusionPx)) return@awaitEachGesture
        awaitSwipeDeltaX(down, thresholds)?.let(onSwipe)
    }
}

// Do not reject `down.isConsumed`: clickable children consume Press to claim taps, not horizontal drags.
private fun PointerInputChange.isEligibleSwipeStart(widthPx: Int, edgeExclusionPx: Float): Boolean =
    widthPx > edgeExclusionPx * 2f &&
        position.x >= edgeExclusionPx &&
        position.x <= widthPx - edgeExclusionPx

private data class SwipeThresholds(val distancePx: Float, val flingDistancePx: Float, val flingVelocityPx: Float)

private enum class SwipeOutcome { CONTINUE, CANCELLED, COMPLETED }

private class SwipeDragTracker(
    private val pointerId: PointerId,
    downPosition: Offset,
    downUptimeMillis: Long,
    private val touchSlop: Float,
    private val thresholds: SwipeThresholds,
) {
    private val velocityTracker = VelocityTracker().apply { addPosition(downUptimeMillis, downPosition) }
    var totalDx: Float = 0f
        private set
    private var totalDy: Float = 0f
    private var horizontalLocked: Boolean = false

    fun step(event: PointerEvent): SwipeOutcome {
        val change = event.changes.firstOrNull { it.id == pointerId }
        val multiTouch = event.changes.count { it.pressed } > 1
        if (change == null || multiTouch || change.isConsumed) return SwipeOutcome.CANCELLED

        val delta = change.position - change.previousPosition
        totalDx += delta.x
        totalDy += delta.y
        velocityTracker.addPosition(change.uptimeMillis, change.position)

        return if (change.changedToUpIgnoreConsumed()) {
            finishSwipe(change)
        } else {
            advanceMove(change)
        }
    }

    private fun finishSwipe(change: PointerInputChange): SwipeOutcome {
        val velocityX = velocityTracker.calculateVelocity().x
        val completed = isCompletedTabSwipe(totalDx, totalDy, velocityX, thresholds)
        if (completed) change.consume()
        return if (completed) SwipeOutcome.COMPLETED else SwipeOutcome.CANCELLED
    }

    private fun advanceMove(change: PointerInputChange): SwipeOutcome {
        val absDx = abs(totalDx)
        val absDy = abs(totalDy)
        val verticalDominant = !horizontalLocked && absDy > touchSlop && absDy >= absDx
        if (verticalDominant) return SwipeOutcome.CANCELLED
        if (!horizontalLocked && absDx > touchSlop && absDx > absDy * HORIZONTAL_DOMINANCE_RATIO) {
            horizontalLocked = true
        }
        if (horizontalLocked) change.consume()
        return SwipeOutcome.CONTINUE
    }
}

private suspend fun AwaitPointerEventScope.awaitSwipeDeltaX(
    down: PointerInputChange,
    thresholds: SwipeThresholds,
): Float? {
    val tracker = SwipeDragTracker(
        pointerId = down.id,
        downPosition = down.position,
        downUptimeMillis = down.uptimeMillis,
        touchSlop = viewConfiguration.touchSlop,
        thresholds = thresholds,
    )
    var outcome = SwipeOutcome.CONTINUE
    while (outcome == SwipeOutcome.CONTINUE) {
        outcome = tracker.step(awaitPointerEvent(PointerEventPass.Final))
    }
    return tracker.totalDx.takeIf { outcome == SwipeOutcome.COMPLETED }
}

private fun isCompletedTabSwipe(
    totalDx: Float,
    totalDy: Float,
    velocityX: Float,
    thresholds: SwipeThresholds,
): Boolean {
    val isHorizontal = abs(totalDx) > abs(totalDy) * HORIZONTAL_DOMINANCE_RATIO
    val reachedDistance = abs(totalDx) >= thresholds.distancePx
    val reachedFling = abs(totalDx) >= thresholds.flingDistancePx &&
        abs(velocityX) >= thresholds.flingVelocityPx &&
        totalDx * velocityX > 0f
    return isHorizontal && (reachedDistance || reachedFling)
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
