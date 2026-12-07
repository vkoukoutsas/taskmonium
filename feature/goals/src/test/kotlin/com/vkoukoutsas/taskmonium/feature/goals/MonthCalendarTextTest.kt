package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.DayMark
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

/** CUS-11: month calendar texts. */
class MonthCalendarTextTest {
    @Test
    fun `month title and day descriptions`() {
        assertThat(monthTitle(YearMonth.of(2026, 12), Locale.UK)).isEqualTo("December 2026")
        val day = LocalDate.of(2026, 12, 5)
        assertThat(dayDescription(day, DayMark.REACHED)).isEqualTo("5: reached")
        assertThat(dayDescription(day, DayMark.MISSED)).isEqualTo("5: missed")
        assertThat(dayDescription(day, null)).isEqualTo("5: no result")
    }
}
