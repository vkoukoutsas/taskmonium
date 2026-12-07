package com.vkoukoutsas.taskmonium.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** CUS-11: the month calendar of a daily goal. */
class MonthCalendarTest {
    private val dec1 = LocalDate.of(2026, 12, 1)

    private fun result(first: LocalDate, last: LocalDate = first, status: ResultStatus) = RuleResult(
        ruleUid = "walk",
        unit = ResultUnit.PERIOD,
        window = DateWindow(first, last),
        status = status,
        amount = 1,
        target = 1,
        definition = "{}",
        source = ResultSource.FINAL,
        computedAtMs = 0,
    )

    @Test
    fun `marks days and leaves out longer windows`() {
        val marks = MonthCalendar.marks(
            listOf(
                result(dec1, status = ResultStatus.MET),
                result(dec1.plusDays(1), status = ResultStatus.OVER),
                result(dec1.plusDays(2), status = ResultStatus.PAUSED),
                result(dec1.plusDays(3), dec1.plusDays(9), status = ResultStatus.MET),
            ),
        )

        assertThat(marks).containsExactly(
            dec1,
            DayMark.REACHED,
            dec1.plusDays(1),
            DayMark.MISSED,
            dec1.plusDays(2),
            DayMark.NOT_COUNTED,
        )
        assertThat(MonthCalendar.summary(YearMonth.of(2026, 12), marks)).isEqualTo("1 of 2 days reached")
        assertThat(MonthCalendar.summary(YearMonth.of(2026, 11), marks)).isEqualTo("Nothing counted this month")
    }

    @Test
    fun `weeks are padded to whole weeks from the first weekday`() {
        // 1 Dec 2026 is a Tuesday.
        val monday = MonthCalendar.weeks(YearMonth.of(2026, 12), DayOfWeek.MONDAY)
        assertThat(monday.first()).containsExactly(
            null,
            dec1,
            dec1.plusDays(1),
            dec1.plusDays(2),
            dec1.plusDays(3),
            dec1.plusDays(4),
            dec1.plusDays(5),
        ).inOrder()
        assertThat(monday).hasSize(5)
        assertThat(monday.all { it.size == 7 }).isTrue()

        val sunday = MonthCalendar.weeks(YearMonth.of(2026, 12), DayOfWeek.SUNDAY)
        assertThat(sunday.first().take(3)).containsExactly(null, null, dec1).inOrder()
        assertThat(sunday.flatten().filterNotNull()).hasSize(31)
    }
}
