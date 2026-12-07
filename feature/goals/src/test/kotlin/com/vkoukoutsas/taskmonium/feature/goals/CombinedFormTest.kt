package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** CMB-05: choosing the two goals and the schedule of a combined goal. */
class CombinedFormTest {
    @Test
    fun `at most two parts, a third is refused instead of replacing the first, a second tap removes one`() {
        val two = CombinedForm().toggling("a").toggling("b")
        assertThat(two.partUids).containsExactly("a", "b").inOrder()
        assertThat(two.isFull).isTrue()
        assertThat(two.toggling("c")).isEqualTo(two) // REV-25: nothing is dropped silently
        assertThat(two.toggling("a").partUids).containsExactly("b")
        assertThat(two.toggling("a").isFull).isFalse()
    }

    @Test
    fun `the schedule comes from the shared period and weekday events`() {
        val day = LocalDate.of(2026, 12, 9)
        val form = CombinedForm()
            .scheduling(RuleEditorEvent.SetPeriod(RulePeriod.Once(day, day)))
            .scheduling(RuleEditorEvent.ToggleDay(DayOfWeek.MONDAY))
        assertThat(form.period).isEqualTo(RulePeriod.Once(day, day))
        assertThat(form.days).doesNotContain(DayOfWeek.MONDAY)
    }

    @Test
    fun `only valid at-least goals that are not combined, archived or part-only can be chosen`() {
        val steps = UsageRule(1, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 5000, uid = "s")
        assertThat(CombinedEditorViewModel.isChoosable(steps)).isTrue()
        listOf(
            steps.copy(type = RuleType.LIMIT),
            steps.copy(archivedAt = 1),
            steps.copy(partOnly = true),
            steps.copy(target = RuleTarget.Combined(listOf("a", "b")), amount = UsageRule.COMBINED_AMOUNT),
            steps.copy(target = RuleTarget.NoTarget, enabled = false),
        ).forEach { assertThat(CombinedEditorViewModel.isChoosable(it)).isFalse() }
    }
}
