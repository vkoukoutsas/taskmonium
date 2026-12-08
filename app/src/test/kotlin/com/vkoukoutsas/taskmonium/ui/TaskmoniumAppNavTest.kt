package com.vkoukoutsas.taskmonium.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.navigation.TopLevelDestination
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * UI-05 / A11Y-01: compact phone screens render icon-only bottom navigation; wide screens keep the rail with labels.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h640dp-xhdpi")
class TaskmoniumAppNavTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val res get() = RuntimeEnvironment.getApplication().resources

    @Test
    fun `compact width renders four icon-only tabs with Role Tab, contentDescription and no text labels`() {
        val destinations = TopLevelDestination.visible(fitnessEnabled = true)
        composeRule.setContent {
            TestScaffoldHost(
                destinations = destinations,
                currentTab = TopLevelDestination.SCREEN_TIME,
            )
        }

        assertThat(destinations).hasSize(4)
        destinations.forEach { destination ->
            val label = res.getString(destination.labelRes)
            val tabNode = composeRule.onNode(tabSemanticsMatcher(label))
            tabNode.assertIsDisplayed()
            if (destination == TopLevelDestination.SCREEN_TIME) {
                tabNode.assertIsSelected()
            } else {
                tabNode.assertIsNotSelected()
            }
            assertThat(
                composeRule.onAllNodesWithText(label, useUnmergedTree = true).fetchSemanticsNodes(),
            ).isEmpty()
        }
    }

    @Test
    fun `compact width without fitness renders three tabs and omits fitness`() {
        val destinations = TopLevelDestination.visible(fitnessEnabled = false)
        composeRule.setContent {
            TestScaffoldHost(
                destinations = destinations,
                currentTab = TopLevelDestination.SCREEN_TIME,
            )
        }

        assertThat(destinations).hasSize(3)
        destinations.forEach { destination ->
            val label = res.getString(destination.labelRes)
            composeRule.onNode(tabSemanticsMatcher(label)).assertIsDisplayed()
        }
        val fitnessLabel = res.getString(TopLevelDestination.FITNESS.labelRes)
        composeRule.onNode(hasContentDescription(fitnessLabel)).assertDoesNotExist()
    }

    @Test
    fun `clicking another tab on compact width updates selected state`() {
        val destinations = TopLevelDestination.visible(fitnessEnabled = true)
        composeRule.setContent {
            var currentTab by remember { mutableStateOf(TopLevelDestination.SCREEN_TIME) }
            TestScaffoldHost(
                destinations = destinations,
                currentTab = currentTab,
                onSelectTab = { currentTab = it },
            )
        }

        val screenTimeLabel = res.getString(TopLevelDestination.SCREEN_TIME.labelRes)
        val goalsLabel = res.getString(TopLevelDestination.GOALS.labelRes)

        composeRule.onNode(tabSemanticsMatcher(screenTimeLabel)).assertIsSelected()
        composeRule.onNode(tabSemanticsMatcher(goalsLabel)).assertIsNotSelected().performClick()

        composeRule.onNode(tabSemanticsMatcher(goalsLabel)).assertIsSelected()
        composeRule.onNode(tabSemanticsMatcher(screenTimeLabel)).assertIsNotSelected()
    }

    @Test
    fun `compact width tab touch targets are at least 48dp in light, dark and 2x font scale`() {
        var darkTheme by mutableStateOf(false)
        var fontScale by mutableFloatStateOf(1.0f)
        var minWidthPx = 0f
        var minHeightPx = 0f
        val destinations = TopLevelDestination.visible(fitnessEnabled = true)
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            val scaledDensity = Density(density = baseDensity.density, fontScale = fontScale)
            minWidthPx = with(scaledDensity) { MIN_TOUCH_TARGET.toPx() }
            minHeightPx = with(scaledDensity) { MIN_TOUCH_TARGET.toPx() }
            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                TaskmoniumTheme(darkTheme = darkTheme, dynamicColor = false) {
                    FloatingIconNavigationBar(
                        destinations = destinations,
                        currentTab = TopLevelDestination.FITNESS,
                        onSelectTab = {},
                    )
                }
            }
        }

        val scenarios = listOf(
            false to 1.0f,
            true to 1.0f,
            false to LARGE_FONT_SCALE,
            true to LARGE_FONT_SCALE,
        )
        scenarios.forEach { (isDark, scale) ->
            darkTheme = isDark
            fontScale = scale
            composeRule.waitForIdle()
            destinations.forEach { destination ->
                val label = res.getString(destination.labelRes)
                val bounds = composeRule.onNode(tabSemanticsMatcher(label)).fetchSemanticsNode().boundsInRoot
                assertThat(bounds.width).isAtLeast(minWidthPx)
                assertThat(bounds.height).isAtLeast(minHeightPx)
            }
        }
    }

    @Test
    fun `non-tab route hides navigation chrome on compact width`() {
        val destinations = TopLevelDestination.visible(fitnessEnabled = true)
        composeRule.setContent {
            TestScaffoldHost(
                destinations = destinations,
                currentTab = null,
            )
        }

        destinations.forEach { destination ->
            val label = res.getString(destination.labelRes)
            composeRule.onNode(hasContentDescription(label)).assertDoesNotExist()
            assertThat(
                composeRule.onAllNodesWithText(label, useUnmergedTree = true).fetchSemanticsNodes(),
            ).isEmpty()
        }
    }

    @Test
    fun `compact width positions snackbar above floating bottom icons`() {
        val destinations = TopLevelDestination.visible(fitnessEnabled = true)
        val snackbarHostState = SnackbarHostState()
        val snackbarMessage = "Usage access was turned off"
        lateinit var scope: CoroutineScope
        composeRule.setContent {
            scope = rememberCoroutineScope()
            TestScaffoldHost(
                destinations = destinations,
                currentTab = TopLevelDestination.SCREEN_TIME,
                snackbarHostState = snackbarHostState,
            )
        }

        scope.launch { snackbarHostState.showSnackbar(snackbarMessage) }
        composeRule.waitForIdle()

        val snackbarBounds = composeRule.onNode(hasText(snackbarMessage)).fetchSemanticsNode().boundsInRoot
        val tabLabel = res.getString(TopLevelDestination.SCREEN_TIME.labelRes)
        val tabBounds = composeRule.onNode(tabSemanticsMatcher(tabLabel)).fetchSemanticsNode().boundsInRoot
        assertThat(snackbarBounds.bottom).isAtMost(tabBounds.top)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w840dp-h800dp-xhdpi")
    fun `wide width renders navigation rail with visible tab labels`() {
        val destinations = TopLevelDestination.visible(fitnessEnabled = true)
        composeRule.setContent {
            TestScaffoldHost(
                destinations = destinations,
                currentTab = TopLevelDestination.SCREEN_TIME,
            )
        }

        destinations.forEach { destination ->
            val label = res.getString(destination.labelRes)
            val railItem = composeRule.onNode(hasText(label) and isSelectable())
            railItem.assertIsDisplayed()
            if (destination == TopLevelDestination.SCREEN_TIME) {
                railItem.assertIsSelected()
            } else {
                railItem.assertIsNotSelected()
            }
        }
    }

    @Composable
    private fun TestScaffoldHost(
        destinations: List<TopLevelDestination>,
        currentTab: TopLevelDestination?,
        onSelectTab: (TopLevelDestination) -> Unit = {},
        snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    ) {
        TaskmoniumTheme(dynamicColor = false) {
            TaskmoniumAppScaffold(
                destinations = destinations,
                currentTab = currentTab,
                onSelectTab = onSelectTab,
                snackbarHostState = snackbarHostState,
            ) {
                Box(Modifier.fillMaxSize())
            }
        }
    }

    private fun tabSemanticsMatcher(label: String): SemanticsMatcher = hasContentDescription(label) and
        isSelectable() and
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    private companion object {
        const val LARGE_FONT_SCALE = 2.0f
        val MIN_TOUCH_TARGET = 48.dp
    }
}
