package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsToggleable
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.GoalGroup
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** REV-23: the group editor's goal rows are one toggle each; the history legend names every mark. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoalSemanticsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `a goal row in the group editor is a single toggle that reports its state`() {
        val events = mutableListOf<GoalGroupsEvent>()
        val state = GoalGroupsUiState.Success(
            groups = emptyList<GoalGroup>(),
            goals = listOf(GoalChoice("a", "Run"), GoalChoice("b", "Read")),
            draft = GroupDraft(uid = "", name = "Morning", ruleUids = setOf("a")),
        )
        composeRule.setContent {
            TaskmoniumTheme { GoalGroupsContent(state, events::add, onBack = {}) }
        }

        composeRule.onNode(hasText("Run")).assertIsToggleable().assertIsOn()
        composeRule.onNode(hasText("Read")).assertIsToggleable().assertIsOff()
        composeRule.onNode(hasText("Read")).performClick()
        assertThat(events).containsExactly(GoalGroupsEvent.Toggle("b"))
    }

    @Test
    fun `the history legend names reached, missed and not counted for sighted users only`() {
        composeRule.setContent { TaskmoniumTheme { HistoryLegend() } }

        // The strip's own description already speaks the counts, so the legend stays out of the merged tree.
        composeRule.onNodeWithText("Reached", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Missed", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Not counted", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Reached").assertDoesNotExist()
    }
}
