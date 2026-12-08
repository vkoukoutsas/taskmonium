package com.vkoukoutsas.taskmonium.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.navigation.TopLevelDestination
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * UI-04: horizontal swipe between main tabs on compact layouts, with conflict protection for edges,
 * vertical scrolling, and horizontally scrollable children.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h640dp-xhdpi")
class TaskmoniumAppSwipeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `swipe left advances through visible tabs in order`() {
        val selected = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            var currentTab by remember { mutableStateOf(TopLevelDestination.SCREEN_TIME) }
            SwipeTestHost(
                destinations = TopLevelDestination.visible(fitnessEnabled = true),
                currentTab = currentTab,
                onSelectTab = {
                    selected += it
                    currentTab = it
                },
            )
        }

        swipeHorizontalLeft()
        swipeHorizontalLeft()
        swipeHorizontalLeft()

        assertThat(selected).containsExactly(
            TopLevelDestination.FITNESS,
            TopLevelDestination.GOALS,
            TopLevelDestination.SETTINGS,
        ).inOrder()
    }

    @Test
    fun `swipe right moves back through visible tabs in order`() {
        val selected = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            var currentTab by remember { mutableStateOf(TopLevelDestination.SETTINGS) }
            SwipeTestHost(
                destinations = TopLevelDestination.visible(fitnessEnabled = true),
                currentTab = currentTab,
                onSelectTab = {
                    selected += it
                    currentTab = it
                },
            )
        }

        swipeHorizontalRight()
        swipeHorizontalRight()
        swipeHorizontalRight()

        assertThat(selected).containsExactly(
            TopLevelDestination.GOALS,
            TopLevelDestination.FITNESS,
            TopLevelDestination.SCREEN_TIME,
        ).inOrder()
    }

    @Test
    fun `right swipe on first tab does not trigger onSelectTab`() {
        val selected = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            SwipeTestHost(
                destinations = TopLevelDestination.visible(fitnessEnabled = true),
                currentTab = TopLevelDestination.SCREEN_TIME,
                onSelectTab = { selected += it },
            )
        }

        swipeHorizontalRight()

        assertThat(selected).isEmpty()
    }

    @Test
    fun `left swipe on last tab does not trigger onSelectTab`() {
        val selected = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            SwipeTestHost(
                destinations = TopLevelDestination.visible(fitnessEnabled = true),
                currentTab = TopLevelDestination.SETTINGS,
                onSelectTab = { selected += it },
            )
        }

        swipeHorizontalLeft()

        assertThat(selected).isEmpty()
    }

    @Test
    fun `works when fitness is disabled`() {
        val selected = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            var currentTab by remember { mutableStateOf(TopLevelDestination.SCREEN_TIME) }
            SwipeTestHost(
                destinations = TopLevelDestination.visible(fitnessEnabled = false),
                currentTab = currentTab,
                onSelectTab = {
                    selected += it
                    currentTab = it
                },
            )
        }

        swipeHorizontalLeft()
        swipeHorizontalLeft()
        swipeHorizontalRight()
        swipeHorizontalRight()

        assertThat(selected).containsExactly(
            TopLevelDestination.GOALS,
            TopLevelDestination.SETTINGS,
            TopLevelDestination.GOALS,
            TopLevelDestination.SCREEN_TIME,
        ).inOrder()
    }

    @Test
    fun `disabled when currentTab is null`() {
        val selected = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            SwipeTestHost(
                destinations = TopLevelDestination.visible(fitnessEnabled = true),
                currentTab = null,
                onSelectTab = { selected += it },
            )
        }

        swipeHorizontalLeft()
        swipeHorizontalRight()

        assertThat(selected).isEmpty()
    }

    @Test
    fun `disabled when adaptiveLayoutType is NavigationRail`() {
        val selected = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            SwipeTestHost(
                destinations = TopLevelDestination.visible(fitnessEnabled = true),
                currentTab = TopLevelDestination.FITNESS,
                adaptiveLayoutType = NavigationSuiteType.NavigationRail,
                onSelectTab = { selected += it },
            )
        }

        swipeHorizontalLeft()
        swipeHorizontalRight()

        assertThat(selected).isEmpty()
    }

    @Test
    fun `ignores gestures starting near left or right screen edge`() {
        val selected = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            SwipeTestHost(
                destinations = TopLevelDestination.visible(fitnessEnabled = true),
                currentTab = TopLevelDestination.FITNESS,
                onSelectTab = { selected += it },
            )
        }

        composeRule.onNodeWithTag(CONTENT_TAG).performTouchInput {
            val edgeOffsetPx = 12.dp.toPx()
            val spanPx = 200.dp.toPx()
            swipe(
                start = Offset(edgeOffsetPx, centerY),
                end = Offset(edgeOffsetPx + spanPx, centerY),
                durationMillis = 200L,
            )
            swipe(
                start = Offset(width - edgeOffsetPx, centerY),
                end = Offset(width - edgeOffsetPx - spanPx, centerY),
                durationMillis = 200L,
            )
        }

        assertThat(selected).isEmpty()
    }

    @Test
    fun `ignores vertical scroll gestures`() {
        val selected = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            SwipeTestHost(
                destinations = TopLevelDestination.visible(fitnessEnabled = true),
                currentTab = TopLevelDestination.FITNESS,
                onSelectTab = { selected += it },
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .testTag(CONTENT_TAG),
                ) {
                    repeat(30) { index ->
                        Box(Modifier.fillMaxWidth().height(60.dp)) {
                            Text("Row $index")
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithTag(CONTENT_TAG).performTouchInput {
            swipe(
                start = Offset(centerX, height * 0.7f),
                end = Offset(centerX, height * 0.2f),
                durationMillis = 200L,
            )
            swipe(
                start = Offset(centerX, height * 0.2f),
                end = Offset(centerX + 40.dp.toPx(), height * 0.7f),
                durationMillis = 200L,
            )
        }

        assertThat(selected).isEmpty()
    }

    @Test
    fun `ignores drags consumed by horizontally scrollable child`() {
        val selected = mutableListOf<TopLevelDestination>()
        lateinit var rowScroll: ScrollState
        composeRule.setContent {
            rowScroll = rememberScrollState()
            SwipeTestHost(
                destinations = TopLevelDestination.visible(fitnessEnabled = true),
                currentTab = TopLevelDestination.FITNESS,
                onSelectTab = { selected += it },
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(80.dp)
                            .horizontalScroll(rowScroll)
                            .testTag(SCROLL_ROW_TAG),
                    ) {
                        repeat(12) { index ->
                            Box(Modifier.width(80.dp).height(80.dp)) {
                                Text("Chip $index")
                            }
                        }
                    }
                    Box(Modifier.fillMaxSize().testTag(CONTENT_TAG))
                }
            }
        }

        // At scroll bound (value == 0), dragging right must stay with the child and not switch tabs.
        composeRule.onNodeWithTag(SCROLL_ROW_TAG).performTouchInput {
            swipe(
                start = Offset(width * 0.25f, centerY),
                end = Offset(width * 0.75f, centerY),
                durationMillis = 200L,
            )
        }
        composeRule.waitForIdle()
        assertThat(rowScroll.value).isEqualTo(0)
        assertThat(selected).isEmpty()

        // Dragging left inside the scrollable row scrolls the row and does not switch tabs.
        composeRule.onNodeWithTag(SCROLL_ROW_TAG).performTouchInput {
            swipe(
                start = Offset(width * 0.75f, centerY),
                end = Offset(width * 0.25f, centerY),
                durationMillis = 200L,
            )
        }
        composeRule.waitForIdle()
        assertThat(rowScroll.value).isGreaterThan(0)
        assertThat(selected).isEmpty()

        // Dragging on the non-scrollable body below switches tabs normally.
        swipeHorizontalLeft()
        assertThat(selected).containsExactly(TopLevelDestination.GOALS)
    }

    @Test
    fun `short slow drag stays on current tab while fast fling switches`() {
        val selected = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            SwipeTestHost(
                destinations = TopLevelDestination.visible(fitnessEnabled = true),
                currentTab = TopLevelDestination.FITNESS,
                onSelectTab = { selected += it },
            )
        }

        // Slow 48dp drag (< 72dp distance threshold and low velocity) does not switch.
        composeRule.onNodeWithTag(CONTENT_TAG).performTouchInput {
            val startX = width * 0.6f
            swipe(
                start = Offset(startX, centerY),
                end = Offset(startX - 48.dp.toPx(), centerY),
                durationMillis = 500L,
            )
        }
        assertThat(selected).isEmpty()

        // Fast 48dp fling (>= 36dp distance and high velocity) switches to GOALS.
        composeRule.onNodeWithTag(CONTENT_TAG).performTouchInput {
            val startX = width * 0.6f
            swipe(
                start = Offset(startX, centerY),
                end = Offset(startX - 48.dp.toPx(), centerY),
                durationMillis = 40L,
            )
        }
        assertThat(selected).containsExactly(TopLevelDestination.GOALS)
    }

    @Test
    fun `horizontal swipe across clickable child does not trigger child click`() {
        val selected = mutableListOf<TopLevelDestination>()
        var childClicks = 0
        composeRule.setContent {
            SwipeTestHost(
                destinations = TopLevelDestination.visible(fitnessEnabled = true),
                currentTab = TopLevelDestination.FITNESS,
                onSelectTab = { selected += it },
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable { childClicks++ }
                        .testTag(CONTENT_TAG),
                )
            }
        }

        swipeHorizontalLeft()

        assertThat(selected).containsExactly(TopLevelDestination.GOALS)
        assertThat(childClicks).isEqualTo(0)
    }

    @Test
    fun `rtl layout reverses swipe direction`() {
        val selected = mutableListOf<TopLevelDestination>()
        composeRule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                var currentTab by remember { mutableStateOf(TopLevelDestination.SCREEN_TIME) }
                SwipeTestHost(
                    destinations = TopLevelDestination.visible(fitnessEnabled = true),
                    currentTab = currentTab,
                    onSelectTab = {
                        selected += it
                        currentTab = it
                    },
                )
            }
        }

        swipeHorizontalRight()
        swipeHorizontalLeft()

        assertThat(selected).containsExactly(
            TopLevelDestination.FITNESS,
            TopLevelDestination.SCREEN_TIME,
        ).inOrder()
    }

    private fun swipeHorizontalLeft() {
        composeRule.onNodeWithTag(CONTENT_TAG).performTouchInput {
            swipe(
                start = Offset(width * 0.8f, centerY),
                end = Offset(width * 0.2f, centerY),
                durationMillis = 200L,
            )
        }
    }

    private fun swipeHorizontalRight() {
        composeRule.onNodeWithTag(CONTENT_TAG).performTouchInput {
            swipe(
                start = Offset(width * 0.2f, centerY),
                end = Offset(width * 0.8f, centerY),
                durationMillis = 200L,
            )
        }
    }

    @Composable
    private fun SwipeTestHost(
        destinations: List<TopLevelDestination>,
        currentTab: TopLevelDestination?,
        adaptiveLayoutType: NavigationSuiteType = NavigationSuiteType.NavigationBar,
        onSelectTab: (TopLevelDestination) -> Unit = {},
        content: @Composable () -> Unit = { Box(Modifier.fillMaxSize().testTag(CONTENT_TAG)) },
    ) {
        TaskmoniumTheme(dynamicColor = false) {
            TaskmoniumAppScaffold(
                destinations = destinations,
                currentTab = currentTab,
                onSelectTab = onSelectTab,
                snackbarHostState = remember { SnackbarHostState() },
                adaptiveLayoutType = adaptiveLayoutType,
                content = content,
            )
        }
    }

    private companion object {
        const val CONTENT_TAG = "swipe_test_content"
        const val SCROLL_ROW_TAG = "swipe_test_scroll_row"
    }
}
