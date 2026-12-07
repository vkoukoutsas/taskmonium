package com.vkoukoutsas.taskmonium.core.ui

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

/** I18N-01: period titles and labels come from string resources. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PeriodTextsTest {
    private val res get() = RuntimeEnvironment.getApplication().resources
    private val today = LocalDate.of(2026, 12, 3)

    @Test
    fun `titles in English`() {
        assertThat(periodTitle(res, UsagePeriod.Day(today), today)).isEqualTo("Today")
        assertThat(periodTitle(res, UsagePeriod.Day(today.minusDays(1)), today)).isEqualTo("Yesterday")
        assertThat(periodTitle(res, UsagePeriod.Week.containing(LocalDate.of(2026, 11, 25)), today))
            .startsWith("Week 48 · ")
        assertThat(periodShortTitle(res, UsagePeriod.Week.containing(LocalDate.of(2026, 1, 1)), today))
            .isEqualTo("Week 1, 2026")
        assertThat(periodTitle(res, UsagePeriod.Month(YearMonth.of(2026, 9)), today)).isEqualTo("September 2026")
        assertThat(periodTitle(res, UsagePeriod.Year(2026), today)).isEqualTo("2026")
        assertThat(periodTitle(res, UsagePeriod.Rolling.Last24Hours, today)).isEqualTo("Last 24 hours")
        assertThat(periodTitle(res, UsagePeriod.Last7Days, today)).isEqualTo("Last 7 days")
    }

    @Test
    fun `labels and change in English`() {
        assertThat(res.getString(chipLabelRes(PeriodKind.LAST_7_DAYS))).isEqualTo("7d")
        assertThat(changeText(res, -0.12, PeriodKind.WEEK, perDay = false)).isEqualTo("−12 % vs previous week")
        assertThat(changeText(res, 0.08, PeriodKind.LAST_7_DAYS, perDay = true))
            .isEqualTo("+8 % per day vs previous 7 days")
        assertThat(periodNavLabels(PeriodKind.LAST_24H)).isNull()
        assertThat(res.getString(periodNavLabels(PeriodKind.MONTH)!!.previous)).isEqualTo("Previous month")
        assertThat(formatDurationForAccessibility(res, 61 * 60_000L)).isEqualTo("1 hour 1 minute")
        assertThat(formatDurationForAccessibility(res, 0)).isEqualTo("0 minutes")
    }

    @Test
    @Config(qualifiers = "el")
    fun `titles and labels in Greek`() {
        assertThat(periodTitle(res, UsagePeriod.Day(today), today)).isEqualTo("Σήμερα")
        assertThat(periodTitle(res, UsagePeriod.Rolling.Last24Hours, today)).isEqualTo("Τελευταίες 24 ώρες")
        assertThat(periodTitle(res, UsagePeriod.Month(YearMonth.of(2026, 9)), today)).isEqualTo("Σεπτέμβριος 2026")
        assertThat(res.getString(chipLabelRes(PeriodKind.WEEK))).isEqualTo("Εβδομάδα")
        assertThat(changeText(res, -0.12, PeriodKind.WEEK, perDay = false))
            .isEqualTo("−12 % σε σχέση με την προηγούμενη εβδομάδα")
        assertThat(formatDurationForAccessibility(res, 121 * 60_000L)).isEqualTo("2 ώρες 1 λεπτό")
    }
}
