package com.vkoukoutsas.taskmonium.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class UsageRuleTest {
    @Test
    fun `perDayToGo rounds up when remaining is positive`() {
        val glasses = UsageRule(
            1,
            RuleTarget.Custom(CustomKind.AMOUNT, unit = "glasses"),
            RuleType.MIN_GOAL,
            amount = 8,
            period = RulePeriod.Weekly,
            targetLabel = "Water",
        )
        assertThat(RuleProgress(glasses, used = 7, status = RuleStatus.ON_TRACK, daysLeft = 2).perDayToGo).isEqualTo(1L)
        assertThat(RuleProgress(glasses, used = 3, status = RuleStatus.ON_TRACK, daysLeft = 2).perDayToGo).isEqualTo(3L)
        assertThat(RuleProgress(glasses, used = 4, status = RuleStatus.ON_TRACK, daysLeft = 2).perDayToGo).isEqualTo(2L)
        assertThat(RuleProgress(glasses, used = 8, status = RuleStatus.REACHED, daysLeft = 2).perDayToGo).isEqualTo(0L)
        assertThat(RuleProgress(glasses, used = 5, status = RuleStatus.ON_TRACK, daysLeft = 0).perDayToGo).isEqualTo(3L)
    }

    @Test
    fun `combinedPartProblems rejects repeat-count parts`() {
        val steps = UsageRule(1, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 5_000, uid = "steps")
        val repeatSteps = steps.copy(period = RulePeriod.Weekly, repeat = RuleRepeat(RepeatUnit.DAY, 5))
        val ride = UsageRule(
            2,
            RuleTarget.Fitness(RuleMetric.ACTIVITY_SESSIONS, ActivityGroup.CYCLING),
            RuleType.MIN_GOAL,
            1,
            uid = "ride",
        )
        assertThat(combinedPartProblems(listOf(repeatSteps, ride))).containsExactly(RuleProblem.INVALID_PARTS)
        assertThat(combinedPartProblems(listOf(steps, ride))).isEmpty()
    }
}
