package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.DayMark
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** CUS-11: month calendar texts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MonthCalendarTextTest {
    private val res get() = RuntimeEnvironment.getApplication().resources

    @Test
    fun `month title, summary and day descriptions`() {
        val dec = YearMonth.of(2026, 12)
        assertThat(monthTitle(dec, Locale.UK)).isEqualTo("December 2026")
        val day = LocalDate.of(2026, 12, 5)
        assertThat(dayDescription(res, day, DayMark.REACHED)).isEqualTo("5: reached")
        assertThat(dayDescription(res, day, DayMark.MISSED)).isEqualTo("5: missed")
        assertThat(dayDescription(res, day, null)).isEqualTo("5: no result")
        assertThat(monthSummary(res, dec, emptyMap())).isEqualTo("Nothing counted this month")
        assertThat(monthSummary(res, dec, mapOf(day to DayMark.REACHED))).isEqualTo("1 of 1 day reached")
        assertThat(monthSummary(res, dec, mapOf(day to DayMark.REACHED, day.plusDays(1) to DayMark.MISSED)))
            .isEqualTo("1 of 2 days reached")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek calendar summary and day descriptions`() {
        val dec = YearMonth.of(2026, 12)
        val day = LocalDate.of(2026, 12, 5)
        assertThat(dayDescription(res, day, DayMark.REACHED)).isEqualTo("5: επιτεύχθηκε")
        assertThat(monthSummary(res, dec, mapOf(day to DayMark.REACHED, day.plusDays(1) to DayMark.MISSED)))
            .isEqualTo("1 από 2 ημέρες επιτεύχθηκαν")
    }
}
