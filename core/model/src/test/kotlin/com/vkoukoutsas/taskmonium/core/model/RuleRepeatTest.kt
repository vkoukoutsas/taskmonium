package com.vkoukoutsas.taskmonium.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.WeekFields

/** CMB-07: repeat counts ("on 5 days a week", "in 3 weeks a month") and the yearly period. */
class RuleRepeatTest {
    private val all = DayOfWeek.entries.toSet()
    private val weekdays = DayOfWeek.entries.take(5).toSet()

    @Test
    fun `the count is capped by what the period can have on the goal's days`() {
        assertThat(RuleRepeat.maxCount(RepeatUnit.DAY, RulePeriod.Weekly, all)).isEqualTo(7)
        assertThat(RuleRepeat.maxCount(RepeatUnit.DAY, RulePeriod.Weekly, weekdays)).isEqualTo(5)
        assertThat(RuleRepeat.maxCount(RepeatUnit.DAY, RulePeriod.Monthly, all)).isEqualTo(31)
        assertThat(RuleRepeat.maxCount(RepeatUnit.DAY, RulePeriod.Monthly, setOf(DayOfWeek.MONDAY))).isEqualTo(5)
        assertThat(RuleRepeat.maxCount(RepeatUnit.DAY, RulePeriod.Yearly, all)).isEqualTo(366)
        assertThat(RuleRepeat.maxCount(RepeatUnit.WEEK, RulePeriod.Monthly, all)).isEqualTo(5)
        assertThat(RuleRepeat.maxCount(RepeatUnit.WEEK, RulePeriod.Yearly, all)).isEqualTo(53)
        // Days of a day, weeks of a week, and custom dates have no repeat count.
        assertThat(RuleRepeat.maxCount(RepeatUnit.DAY, RulePeriod.Daily, all)).isNull()
        assertThat(RuleRepeat.maxCount(RepeatUnit.WEEK, RulePeriod.Weekly, all)).isNull()
        assertThat(RuleRepeat.maxCount(RepeatUnit.DAY, RulePeriod.Weekly, emptySet())).isNull()
    }

    @Test
    fun `a goal with a repeat count that doesn't fit is invalid`() {
        val walk = UsageRule(
            0,
            RuleTarget.Custom(),
            RuleType.MIN_GOAL,
            1,
            period = RulePeriod.Weekly,
            targetLabel = "Walk",
        )
        assertThat(walk.copy(repeat = RuleRepeat(RepeatUnit.DAY, 5)).problems()).isEmpty()
        assertThat(walk.copy(repeat = RuleRepeat(RepeatUnit.DAY, 8)).problems()).contains(RuleProblem.INVALID_REPEAT)
        assertThat(walk.copy(repeat = RuleRepeat(RepeatUnit.WEEK, 1)).problems())
            .contains(RuleProblem.INVALID_REPEAT)
        assertThat(
            walk.copy(activeDays = weekdays, repeat = RuleRepeat(RepeatUnit.DAY, 6)).problems(),
        ).contains(RuleProblem.INVALID_REPEAT)
    }

    @Test
    fun `the amount of a repeat count is for each day or week`() {
        val steps = UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 8_000)
        val weekly = steps.copy(period = RulePeriod.Weekly, repeat = RuleRepeat(RepeatUnit.DAY, 5))
        assertThat(weekly.unitPeriod).isEqualTo(RulePeriod.Daily)
        assertThat(weekly.maxAmount()).isEqualTo(RuleMetric.STEPS.maxPerDay)
        assertThat(weekly.unitCopy().period).isEqualTo(RulePeriod.Daily)
        assertThat(weekly.unitCopy().repeat).isNull()
        val monthly = steps.copy(period = RulePeriod.Monthly, repeat = RuleRepeat(RepeatUnit.WEEK, 3))
        assertThat(monthly.unitPeriod).isEqualTo(RulePeriod.Weekly)
    }

    @Test
    fun `days of a window are its active days`() {
        val week = DateWindow(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 13))
        val units = RuleRepeat(RepeatUnit.DAY, 3).unitsOf(week, weekdays, WeekFields.ISO)
        assertThat(units).hasSize(5)
        assertThat(units.first()).isEqualTo(DateWindow(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 7)))
        assertThat(units.last().last).isEqualTo(LocalDate.of(2026, 12, 11))
    }

    @Test
    fun `weeks count in the month they end in (C10)`() {
        val december = RulePeriod.Monthly.windowFor(LocalDate.of(2026, 12, 15))!!
        val units = RuleRepeat(RepeatUnit.WEEK, 2).unitsOf(december, all, WeekFields.ISO)
        // ISO weeks ending Dec 6, 13, 20, 27; Nov 30 – Dec 6 counts in December, Dec 28 – Jan 3 in January.
        assertThat(units.map { it.last }).containsExactly(
            LocalDate.of(2026, 12, 6),
            LocalDate.of(2026, 12, 13),
            LocalDate.of(2026, 12, 20),
            LocalDate.of(2026, 12, 27),
        ).inOrder()
        assertThat(units.first().first).isEqualTo(LocalDate.of(2026, 11, 30))
        // Sunday-first weeks end on Saturdays.
        val sundayWeeks = RuleRepeat(RepeatUnit.WEEK, 2).unitsOf(december, all, WeekFields.SUNDAY_START)
        assertThat(sundayWeeks.map { it.last.dayOfWeek }.toSet()).containsExactly(DayOfWeek.SATURDAY)
        assertThat(sundayWeeks).hasSize(4)
    }

    @Test
    fun `a year has 52 or 53 weeks ending in it`() {
        fun weeks(year: Int) = RuleRepeat(RepeatUnit.WEEK, 1)
            .unitsOf(RulePeriod.Yearly.windowFor(LocalDate.of(year, 6, 1))!!, all, WeekFields.ISO).size
        assertThat(weeks(2026)).isEqualTo(52)
        assertThat(weeks(2027)).isEqualTo(52)
        // 2028 starts on a Saturday and is a leap year: Sundays Jan 2 .. Dec 31 are 53 week ends.
        assertThat(weeks(2028)).isEqualTo(53)
    }

    @Test
    fun `the yearly period is the calendar year`() {
        val window = RulePeriod.Yearly.windowFor(LocalDate.of(2028, 3, 4))!!
        assertThat(window).isEqualTo(DateWindow(LocalDate.of(2028, 1, 1), LocalDate.of(2028, 12, 31)))
        assertThat(RulePeriod.Yearly.amountSuffix()).isEqualTo("a year")
    }

    @Test
    fun `texts say how often and how far along`() {
        assertThat(RuleRepeat(RepeatUnit.DAY, 5).phrase(RulePeriod.Weekly)).isEqualTo("on 5 days a week")
        assertThat(RuleRepeat(RepeatUnit.WEEK, 1).phrase(RulePeriod.Monthly)).isEqualTo("in 1 week a month")
        assertThat(RepeatProgress(RepeatUnit.DAY, 3, 5, 4).summary(RulePeriod.Weekly))
            .isEqualTo("3 of 5 days · 4 days left")
        assertThat(RepeatProgress(RepeatUnit.WEEK, 1, 3, 1).summary(RulePeriod.Monthly))
            .isEqualTo("No longer possible this month")
        assertThat(RepeatProgress(RepeatUnit.DAY, 5, 5, 2).summary(RulePeriod.Weekly)).isEqualTo("Done: 5 of 5 days")
    }
}
