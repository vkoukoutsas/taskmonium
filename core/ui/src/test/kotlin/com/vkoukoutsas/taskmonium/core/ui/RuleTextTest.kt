package com.vkoukoutsas.taskmonium.core.ui

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RepeatProgress
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RuleTextTest {
    private val res get() = RuntimeEnvironment.getApplication().resources
    private val today = LocalDate.of(2026, 12, 7)

    @Test
    fun `rule amount, repeat, and status texts in English`() {
        val steps = UsageRule(
            1,
            RuleTarget.Fitness(RuleMetric.STEPS),
            RuleType.MIN_GOAL,
            8_000,
            period = RulePeriod.Weekly,
            repeat = RuleRepeat(RepeatUnit.DAY, 5),
        )
        assertThat(ruleAmountText(res, steps)).isEqualTo("At least 8,000 steps on 5 days a week")
        val repeatProgress = RuleProgress(
            steps,
            used = 0,
            status = RuleStatus.ON_TRACK,
            repeat = RepeatProgress(RepeatUnit.DAY, done = 3, count = 5, left = 4),
        )
        assertThat(statusText(res, repeatProgress, today)).isEqualTo("3 of 5 days · 4 days left")

        val once = UsageRule(
            2,
            RuleTarget.Custom(CustomKind.CHECK),
            RuleType.MIN_GOAL,
            1,
            period = RulePeriod.Once(today, today.plusDays(2)),
        )
        assertThat(ruleAmountText(res, once)).isEqualTo("By 9 Dec")
        assertThat(statusText(res, RuleProgress(once, 0, RuleStatus.OVERDUE), today.plusDays(5)))
            .isEqualTo("Overdue by 3 days")
        assertThat(activeDaysText(res, setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))).isEqualTo("Weekends")
    }

    @Test
    fun `combined goal texts in English`() {
        val ride = UsageRule(
            1,
            RuleTarget.Fitness(RuleMetric.ACTIVITY_SESSIONS, ActivityGroup.CYCLING),
            RuleType.MIN_GOAL,
            1,
        )
        val app = UsageRule(2, RuleTarget.App("duo"), RuleType.MIN_GOAL, 20)
        assertThat(combinedPartText(res, ride, "Cycling")).isEqualTo("a ride")
        assertThat(combinedPartText(res, app, "Duolingo")).isEqualTo("20m of Duolingo")
        assertThat(combinedGoalText(res, listOf("a ride", "20m of Duolingo"), RulePeriod.Daily))
            .isEqualTo("a ride or 20m of Duolingo today")
    }

    @Test
    @Config(qualifiers = "el")
    fun `rule amount, repeat, combined, and status texts in Greek`() {
        val steps = UsageRule(
            1,
            RuleTarget.Fitness(RuleMetric.STEPS),
            RuleType.MIN_GOAL,
            8_000,
            period = RulePeriod.Weekly,
            repeat = RuleRepeat(RepeatUnit.DAY, 5),
        )
        assertThat(ruleAmountText(res, steps))
            .isEqualTo("Τουλάχιστον 8.000 βήματα σε 5 ημέρες την εβδομάδα")
        val repeatProgress = RuleProgress(
            steps,
            used = 0,
            status = RuleStatus.ON_TRACK,
            repeat = RepeatProgress(RepeatUnit.DAY, done = 4, count = 5, left = 1),
        )
        assertThat(statusText(res, repeatProgress, today))
            .isEqualTo("4 από 5 ημέρες · απομένει 1 ημέρα")

        val limit = UsageRule(2, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60)
        assertThat(ruleAmountText(res, limit)).isEqualTo("Το πολύ 1h 00m την ημέρα")
        assertThat(statusText(res, RuleProgress(limit, 72 * 60_000L, RuleStatus.EXCEEDED), today))
            .isEqualTo("Υπέρβαση κατά 12m")
        assertThat(activeDaysText(res, setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)))
            .isEqualTo("Σαββατοκύριακα")

        val ride = UsageRule(
            3,
            RuleTarget.Fitness(RuleMetric.ACTIVITY_SESSIONS, ActivityGroup.CYCLING),
            RuleType.MIN_GOAL,
            1,
        )
        assertThat(combinedPartText(res, ride, "Ποδήλατο")).isEqualTo("μια διαδρομή")
        assertThat(combinedGoalText(res, listOf("μια διαδρομή", "20m Duolingo"), RulePeriod.Daily))
            .isEqualTo("μια διαδρομή ή 20m Duolingo σήμερα")
    }
}
