package com.vkoukoutsas.taskmonium.feature.goals

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.domain.RuleTargetInfo
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** CMB-08: goal editor text fields stay scrolled into view above the keyboard at normal and 2x font scale. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EditorImeLayoutTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val res get() = RuntimeEnvironment.getApplication().resources

    @Test
    fun `combined editor scrolls name field above IME at 2x font scale`() {
        var hostView: View? = null
        val state = combinedEditingState()
        composeRule.setContent {
            hostView = LocalView.current
            LargeFontHost {
                CombinedEditorContent(
                    uiState = state,
                    onEvent = {},
                    onClose = {},
                )
            }
        }

        val nameLabel = res.getString(R.string.goals_combined_name_label)
        assertFieldStaysAboveIme(
            hostView = checkNotNull(hostView),
            matcher = hasSetTextAction() and hasText(nameLabel),
        )
    }

    @Test
    @Config(qualifiers = "el")
    fun `combined editor renders and keeps name field visible above IME in Greek at 2x font scale`() {
        var hostView: View? = null
        composeRule.setContent {
            hostView = LocalView.current
            LargeFontHost {
                CombinedEditorContent(
                    uiState = combinedEditingState(),
                    onEvent = {},
                    onClose = {},
                )
            }
        }

        val nameLabel = res.getString(R.string.goals_combined_name_label)
        assertThat(nameLabel).isEqualTo("Όνομα (προαιρετικό)")
        assertFieldStaysAboveIme(
            hostView = checkNotNull(hostView),
            matcher = hasSetTextAction() and hasText(nameLabel),
        )
    }

    @Test
    fun `rule editor scrolls name, unit and amount fields above IME and handles problem scroll at 2x font scale`() {
        var hostView: View? = null
        val state = customAmountEditingState(
            problems = setOf(RuleProblem.NO_NAME, RuleProblem.AMOUNT_OUT_OF_RANGE),
            showProblems = true,
        )
        composeRule.setContent {
            hostView = LocalView.current
            LargeFontHost {
                RuleEditorContent(
                    uiState = state,
                    onEvent = {},
                    onClose = {},
                )
            }
        }

        val view = checkNotNull(hostView)
        val nameLabel = res.getString(R.string.goals_name)
        val unitLabel = res.getString(R.string.goals_custom_unit_label)
        val amountLabel = res.getString(R.string.goals_label_amount)

        assertFieldStaysAboveIme(view, hasSetTextAction() and hasText(amountLabel))
        assertFieldStaysAboveIme(view, hasSetTextAction() and hasText(unitLabel))
        assertFieldStaysAboveIme(view, hasSetTextAction() and hasText(nameLabel))

        // Error-scrolling via viewportCoords still works after IME is dismissed.
        dispatchImeInsets(view, imeBottomPx = 0)
        composeRule.onNodeWithText(res.getString(R.string.goals_save)).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction() and hasText(nameLabel)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "el")
    fun `rule editor renders and keeps fields visible above IME in Greek at 2x font scale`() {
        var hostView: View? = null
        composeRule.setContent {
            hostView = LocalView.current
            LargeFontHost {
                RuleEditorContent(
                    uiState = customAmountEditingState(),
                    onEvent = {},
                    onClose = {},
                )
            }
        }

        val view = checkNotNull(hostView)
        val nameLabel = res.getString(R.string.goals_name)
        val unitLabel = res.getString(R.string.goals_custom_unit_label)
        val amountLabel = res.getString(R.string.goals_label_amount)
        assertThat(nameLabel).isEqualTo("Όνομα")
        assertThat(unitLabel).isEqualTo("Μονάδα (προαιρετικό)")
        assertThat(amountLabel).isEqualTo("Ποσότητα")

        assertFieldStaysAboveIme(view, hasSetTextAction() and hasText(amountLabel))
        assertFieldStaysAboveIme(view, hasSetTextAction() and hasText(unitLabel))
        assertFieldStaysAboveIme(view, hasSetTextAction() and hasText(nameLabel))
    }

    private fun assertFieldStaysAboveIme(hostView: View, matcher: SemanticsMatcher) {
        dispatchImeInsets(hostView, imeBottomPx = 0, navBarBottomPx = NAV_BAR_PX)
        val node = composeRule.onNode(matcher)
        node.performScrollTo().performClick()
        composeRule.waitForIdle()

        val hostBounds = composeRule.onNodeWithTag(HOST_TAG).fetchSemanticsNode().boundsInRoot
        val imeBottomPx = (hostBounds.height * IME_HEIGHT_FRACTION).toInt().coerceAtLeast(MIN_IME_PX)
        dispatchImeInsets(hostView, imeBottomPx = imeBottomPx, navBarBottomPx = NAV_BAR_PX)

        node.assertIsFocused()
        node.assertIsDisplayed()
        val fieldNode: SemanticsNode = node.fetchSemanticsNode()
        val bounds = fieldNode.boundsInRoot
        assertThat(bounds.height).isGreaterThan(0f)
        assertThat(bounds.top).isAtLeast(0f)
        assertThat(bounds.bottom).isAtMost(hostBounds.height - imeBottomPx + BOUNDS_TOLERANCE_PX)
    }

    private fun dispatchImeInsets(view: View, imeBottomPx: Int, navBarBottomPx: Int = 0) {
        composeRule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navBarBottomPx))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, imeBottomPx))
                .build()
            ViewCompat.dispatchApplyWindowInsets(view.rootView, insets)
        }
        composeRule.waitForIdle()
    }

    @Composable
    private fun LargeFontHost(content: @Composable () -> Unit) {
        TaskmoniumTheme {
            val base = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = base.density, fontScale = LARGE_FONT_SCALE),
            ) {
                Box(Modifier.fillMaxSize().testTag(HOST_TAG)) {
                    content()
                }
            }
        }
    }

    private fun combinedEditingState(): CombinedEditorUiState.Editing {
        val choices = listOf(
            PartChoice(
                UsageRule(1, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 5_000, uid = "steps"),
                RuleTargetInfo("Steps"),
            ),
            PartChoice(
                UsageRule(2, RuleTarget.Custom(kind = CustomKind.CHECK), RuleType.MIN_GOAL, 1, uid = "vitamins"),
                RuleTargetInfo("Take vitamins"),
            ),
            PartChoice(
                UsageRule(
                    id = 3,
                    target = RuleTarget.Custom(kind = CustomKind.AMOUNT, unit = "pages"),
                    type = RuleType.MIN_GOAL,
                    amount = 20,
                    uid = "read",
                ),
                RuleTargetInfo("Read"),
            ),
        )
        return CombinedEditorUiState.Editing(
            form = CombinedForm(partUids = listOf("steps", "vitamins")),
            isNew = true,
            choices = choices,
            problems = emptySet(),
            showProblems = false,
        )
    }

    private fun customAmountEditingState(
        problems: Set<RuleProblem> = emptySet(),
        showProblems: Boolean = false,
    ): RuleEditorUiState.Editing = RuleEditorUiState.Editing(
        form = RuleForm(
            target = RuleTarget.Custom(kind = CustomKind.AMOUNT, unit = "glasses"),
            type = RuleType.MIN_GOAL,
            amount = 8,
            name = "Water",
        ),
        isNew = true,
        domain = TrackingDomain.CUSTOM,
        apps = emptyList(),
        categories = emptyList(),
        target = null,
        draftLabel = null,
        problems = problems,
        showProblems = showProblems,
        kind = null,
        amountInput = "8",
    )

    private companion object {
        const val HOST_TAG = "editor_host"
        const val LARGE_FONT_SCALE = 2.0f
        const val NAV_BAR_PX = 48
        const val MIN_IME_PX = 200
        const val IME_HEIGHT_FRACTION = 0.42f
        const val BOUNDS_TOLERANCE_PX = 2f
    }
}
