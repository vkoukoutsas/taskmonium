package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Goals tab closed on open (2026-12-08): the hero ring sat beside the tiles in a `Row(height(IntrinsicSize.Min))`,
 * and the ring's `BoxWithConstraints` can't answer that row's intrinsic-height query. These render the real layouts.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h640dp-xhdpi")
class RuleHeroRingLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val steps = UsageRule(1, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 800)
    private val limit = UsageRule(2, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60)

    @Test
    fun `the ring beside a tile in an intrinsic-height row is measured without crashing`() {
        compose.setContent {
            TaskmoniumTheme {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RuleHeroRing(
                        RuleProgress(steps, 300, RuleStatus.ON_TRACK),
                        RuleTileTarget("Steps"),
                        onClick = {},
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        fixedHeight = true,
                    )
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        RuleTile(
                            RuleProgress(limit, 20 * 60_000L, RuleStatus.ON_TRACK),
                            RuleTileTarget("Screen time"),
                            onClick = {},
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Steps").assertIsDisplayed()
        compose.onNodeWithText("Screen time").assertIsDisplayed()
    }

    @Test
    fun `the ring alone in a list grows with its content`() {
        compose.setContent {
            TaskmoniumTheme {
                Column {
                    RuleHeroRing(
                        RuleProgress(steps, 900, RuleStatus.REACHED),
                        RuleTileTarget("Steps"),
                        onClick = {},
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        compose.onNodeWithText("Steps").assertIsDisplayed()
    }
}
