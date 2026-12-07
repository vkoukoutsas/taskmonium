package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.util.Locale

/** CMB-07: the editors' repeat count ("On some days" / "In some weeks"). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RepeatFormTest {
    private val res get() = RuntimeEnvironment.getApplication().resources
    private val steps = RuleForm(RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, amount = 8_000)
        .withPeriod(RulePeriod.Weekly)
    private val weekdays = DayOfWeek.entries.take(5).toSet()

    @Test
    fun `a count is capped by the period and the goal's days`() {
        val form = steps.withRepeat(RepeatUnit.DAY, 9)
        assertThat(form.repeat).isEqualTo(RuleRepeat(RepeatUnit.DAY, 7))
        assertThat(form.amountPeriod).isEqualTo(RulePeriod.Daily)
        assertThat(form.withDays(weekdays).repeat).isEqualTo(RuleRepeat(RepeatUnit.DAY, 5))
        // Weeks of a week don't exist: nothing changes.
        assertThat(steps.withRepeat(RepeatUnit.WEEK, 2)).isEqualTo(steps)
        assertThat(form.withRepeat(null, 0).repeat).isNull()
    }

    @Test
    fun `changing the period keeps a count that still fits, and drops one that can't`() {
        val form = steps.withRepeat(RepeatUnit.DAY, 5)
        assertThat(form.withPeriod(RulePeriod.Monthly).repeat).isEqualTo(RuleRepeat(RepeatUnit.DAY, 5))
        assertThat(form.withPeriod(RulePeriod.Daily).repeat).isNull()
        val weeks = steps.withPeriod(RulePeriod.Yearly).withRepeat(RepeatUnit.WEEK, 60)
        assertThat(weeks.repeat).isEqualTo(RuleRepeat(RepeatUnit.WEEK, 53))
        assertThat(weeks.withPeriod(RulePeriod.Monthly).repeat).isEqualTo(RuleRepeat(RepeatUnit.WEEK, 5))
    }

    @Test
    fun `the amount of a whole week is capped to one day's when counting days`() {
        val week = steps.copy(amount = 60_000)
        assertThat(week.withRepeat(RepeatUnit.DAY, 5).amount).isEqualTo(RuleMetric.STEPS.maxPerDay.coerceAtMost(60_000))
    }

    @Test
    fun `combined goals count days too`() {
        val form = CombinedForm(period = RulePeriod.Weekly)
            .scheduling(RuleEditorEvent.SetRepeat(RepeatUnit.DAY, 4))
        assertThat(form.repeat).isEqualTo(RuleRepeat(RepeatUnit.DAY, 4))
        assertThat(form.scheduling(RuleEditorEvent.SetPeriod(RulePeriod.Daily)).repeat).isNull()
    }

    @Test
    fun `the summary says how often`() {
        val text = editorSummary(res, steps.withRepeat(RepeatUnit.DAY, 5).withDays(weekdays), Locale.UK)
        assertThat(text).startsWith("At least 8,000 steps on 5 days a week")
        assertThat(text).contains("only Mon–Fri")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek summary says how often in Greek`() {
        val text = editorSummary(
            res,
            steps.withRepeat(RepeatUnit.DAY, 5).withDays(weekdays),
            Locale.forLanguageTag("el-GR"),
        )
        assertThat(text).contains("Τουλάχιστον 8.000 βήματα")
        assertThat(text).contains("5 ημέρες την εβδομάδα")
    }
}
