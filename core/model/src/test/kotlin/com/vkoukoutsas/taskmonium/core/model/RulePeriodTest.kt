package com.vkoukoutsas.taskmonium.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale

class RulePeriodTest {
    private val wednesday = LocalDate.of(2026, 12, 2)

    @Test
    fun `windows for day, ISO and US weeks, month`() {
        assertThat(RulePeriod.Daily.windowFor(wednesday)).isEqualTo(DateWindow(wednesday, wednesday))
        assertThat(RulePeriod.Weekly.windowFor(wednesday, WeekFields.ISO))
            .isEqualTo(DateWindow(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 6)))
        assertThat(RulePeriod.Weekly.windowFor(wednesday, WeekFields.of(Locale.US)))
            .isEqualTo(DateWindow(LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 5)))
        assertThat(RulePeriod.Monthly.windowFor(LocalDate.of(2028, 2, 10)))
            .isEqualTo(DateWindow(LocalDate.of(2028, 2, 1), LocalDate.of(2028, 2, 29)))
    }

    @Test
    fun `custom dates are a window only while today is inside them`() {
        val course = RulePeriod.Custom(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 14))
        assertThat(course.windowFor(LocalDate.of(2026, 11, 30))).isNull()
        assertThat(course.windowFor(LocalDate.of(2026, 12, 1))?.days).isEqualTo(14)
        assertThat(course.windowFor(LocalDate.of(2026, 12, 14))?.daysLeft(LocalDate.of(2026, 12, 14))).isEqualTo(1)
        assertThat(course.windowFor(LocalDate.of(2026, 12, 15))).isNull()
        assertThat(course.maxDays).isEqualTo(14)
    }

    @Test
    fun `days left counts today`() {
        val week = RulePeriod.Weekly.windowFor(wednesday)!!
        assertThat(week.daysLeft(wednesday)).isEqualTo(5) // Wed..Sun
    }

    @Test
    fun `amount limits scale with the period, custom dates must be ordered and within a year`() {
        fun rule(minutes: Int, period: RulePeriod) =
            UsageRule(0, RuleTarget.TotalScreenTime, RuleType.MIN_GOAL, minutes, period = period)
        assertThat(rule(1441, RulePeriod.Daily).problems()).containsExactly(RuleProblem.MINUTES_OUT_OF_RANGE)
        assertThat(rule(7 * 1440, RulePeriod.Weekly).problems()).isEmpty()
        assertThat(rule(7 * 1440 + 1, RulePeriod.Weekly).problems()).containsExactly(RuleProblem.MINUTES_OUT_OF_RANGE)
        assertThat(rule(31 * 1440, RulePeriod.Monthly).problems()).isEmpty()
        val backwards = RulePeriod.Custom(LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 1))
        assertThat(rule(60, backwards).problems()).containsExactly(RuleProblem.INVALID_DATES)
        val tooLong = RulePeriod.Custom(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 2))
        assertThat(rule(60, tooLong).problems()).containsExactly(RuleProblem.INVALID_DATES)
        // Weekdays only matter for daily rules.
        assertThat(rule(60, RulePeriod.Weekly).copy(activeDays = emptySet()).problems()).isEmpty()
    }

    @Test
    fun `texts for amounts and windows`() {
        assertThat(RulePeriod.Weekly.amountSuffix()).isEqualTo("a week")
        assertThat(RulePeriod.Monthly.windowPhrase()).isEqualTo("this month")
        val course = RulePeriod.Custom(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 14))
        assertThat(course.amountSuffix(Locale.UK)).isEqualTo("from 1 Dec to 14 Dec")
        assertThat(Durations.format(600 * 60_000L)).isEqualTo("10h 00m")
    }
}
