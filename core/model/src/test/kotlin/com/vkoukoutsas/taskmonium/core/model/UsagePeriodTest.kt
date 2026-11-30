package com.vkoukoutsas.taskmonium.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

class UsagePeriodTest {
    private val athens = ZoneId.of("Europe/Athens")
    private val today = LocalDate.of(2026, 11, 30) // a Monday, ISO week 49
    private val now = today.atTime(15, 0).atZone(athens).toInstant().toEpochMilli()

    private fun millis(dateTime: LocalDateTime, zone: ZoneId = athens) =
        dateTime.atZone(zone).toInstant().toEpochMilli()

    // --- Day ------------------------------------------------------------------------------------------------------

    @Test
    fun `day spans local midnight to next midnight with 24 hourly buckets`() {
        val range = UsagePeriod.Day(today).range(now, athens)
        assertThat(range.fromMillis).isEqualTo(millis(today.atStartOfDay()))
        assertThat(range.toMillis).isEqualTo(millis(today.plusDays(1).atStartOfDay()))
        assertThat(UsagePeriod.Day(today).buckets(now, athens)).hasSize(24)
    }

    @Test
    fun `spring-forward day has 23 hours and 23 buckets`() {
        val day = UsagePeriod.Day(LocalDate.of(2026, 3, 29))
        assertThat(day.range(now, athens).durationMillis).isEqualTo(23 * HOUR)
        val buckets = day.buckets(now, athens)
        assertThat(buckets).hasSize(23)
        assertThat(buckets.map { it.start.hour }).doesNotContain(3) // 03:00 doesn't exist that night
    }

    @Test
    fun `fall-back day has 25 hours and 25 buckets`() {
        val day = UsagePeriod.Day(LocalDate.of(2026, 10, 25))
        assertThat(day.range(now, athens).durationMillis).isEqualTo(25 * HOUR)
        val buckets = day.buckets(now, athens)
        assertThat(buckets).hasSize(25)
        assertThat(buckets.count { it.start.hour == 3 }).isEqualTo(2) // 03:00 happens twice
    }

    @Test
    fun `day navigation moves one day`() {
        assertThat(UsagePeriod.Day(today).previous()).isEqualTo(UsagePeriod.Day(today.minusDays(1)))
        assertThat(UsagePeriod.Day(today).next()).isEqualTo(UsagePeriod.Day(today.plusDays(1)))
    }

    // --- Rolling ----------------------------------------------------------------------------------------------------

    @Test
    fun `rolling 24h at 15h00 counts yesterday 15h00 to now`() {
        val range = UsagePeriod.Rolling.Last24Hours.range(now, athens)
        assertThat(range.fromMillis).isEqualTo(millis(today.minusDays(1).atTime(15, 0)))
        assertThat(range.toMillis).isEqualTo(now)
        assertThat(range.firstDay).isEqualTo(today.minusDays(1))
        assertThat(range.lastDay).isEqualTo(today)
    }

    @Test
    fun `rolling windows count real hours across DST`() {
        val afterSpringForward = millis(LocalDate.of(2026, 3, 29).atTime(12, 0))
        val range = UsagePeriod.Rolling.Last24Hours.range(afterSpringForward, athens)
        assertThat(range.durationMillis).isEqualTo(24 * HOUR)
        assertThat(UsagePeriod.Rolling.Last48Hours.buckets(afterSpringForward, athens)).hasSize(48)
    }

    @Test
    fun `rolling buckets add up to the range`() {
        val period = UsagePeriod.Rolling.Last48Hours
        val buckets = period.buckets(now, athens)
        assertThat(buckets).hasSize(48)
        assertThat(buckets.first().fromMillis).isEqualTo(period.range(now, athens).fromMillis)
        assertThat(buckets.last().toMillis).isEqualTo(now)
        assertThat(buckets.sumOf { it.toMillis - it.fromMillis }).isEqualTo(48 * HOUR)
    }

    @Test
    fun `rolling windows have no navigation and are always current`() {
        assertThat(UsagePeriod.Rolling.Last24Hours.previous()).isNull()
        assertThat(UsagePeriod.Rolling.Last24Hours.next()).isNull()
        assertThat(UsagePeriod.Rolling.Last24Hours.isCurrent(today)).isTrue()
    }

    // --- Last 7 days ------------------------------------------------------------------------------------------------

    @Test
    fun `last 7 days is today plus the 6 previous calendar days`() {
        val range = UsagePeriod.Last7Days.range(now, athens)
        assertThat(range.firstDay).isEqualTo(today.minusDays(6))
        assertThat(range.lastDay).isEqualTo(today)
        assertThat(range.fromMillis).isEqualTo(millis(today.minusDays(6).atStartOfDay()))
        assertThat(range.toMillis).isEqualTo(millis(today.plusDays(1).atStartOfDay()))
        assertThat(UsagePeriod.Last7Days.buckets(now, athens).map { it.start.toLocalDate() })
            .containsExactlyElementsIn((6L downTo 0L).map { today.minusDays(it) }).inOrder()
        assertThat(UsagePeriod.Last7Days.previous()).isNull()
    }

    // --- Week -------------------------------------------------------------------------------------------------------

    @Test
    fun `ISO week starts Monday and is numbered`() {
        val week = UsagePeriod.Week.containing(LocalDate.of(2026, 11, 26))
        assertThat(week.start).isEqualTo(LocalDate.of(2026, 11, 23))
        assertThat(week.lastDay).isEqualTo(LocalDate.of(2026, 11, 29))
        assertThat(week.weekNumber).isEqualTo(48)
        assertThat(week.weekBasedYear).isEqualTo(2026)
        assertThat(week.buckets(now, athens)).hasSize(7)
        assertThat(week.next().weekNumber).isEqualTo(49)
    }

    @Test
    fun `ISO week 1 of 2026 starts in December 2025`() {
        val week = UsagePeriod.Week.containing(LocalDate.of(2026, 1, 1))
        assertThat(week.start).isEqualTo(LocalDate.of(2025, 12, 29))
        assertThat(week.weekNumber).isEqualTo(1)
        assertThat(week.weekBasedYear).isEqualTo(2026)
    }

    @Test
    fun `2026 has an ISO week 53 and week 1 of 2027 starts on 4 January`() {
        val week53 = UsagePeriod.Week.containing(LocalDate.of(2027, 1, 2))
        assertThat(week53.start).isEqualTo(LocalDate.of(2026, 12, 28))
        assertThat(week53.weekNumber).isEqualTo(53)
        assertThat(week53.weekBasedYear).isEqualTo(2026)
        val week1 = week53.next()
        assertThat(week1.start).isEqualTo(LocalDate.of(2027, 1, 4))
        assertThat(week1.weekNumber).isEqualTo(1)
        assertThat(week1.weekBasedYear).isEqualTo(2027)
    }

    @Test
    fun `locale weeks start on Sunday in the US`() {
        val us = WeekStart.LOCALE.weekFields(Locale.US)
        val week = UsagePeriod.Week.containing(today, us)
        assertThat(week.start).isEqualTo(LocalDate.of(2026, 11, 29))
        assertThat(WeekStart.ISO.weekFields(Locale.US)).isEqualTo(WeekFields.ISO)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `week must start on the first day of the week`() {
        UsagePeriod.Week(LocalDate.of(2026, 11, 25))
    }

    @Test
    fun `week containing a DST change has 7 day buckets and 167 hours`() {
        val week = UsagePeriod.Week.containing(LocalDate.of(2026, 3, 29))
        assertThat(week.buckets(now, athens)).hasSize(7)
        assertThat(week.range(now, athens).durationMillis).isEqualTo(167 * HOUR)
    }

    // --- Month / Year -----------------------------------------------------------------------------------------------

    @Test
    fun `month has one bucket per day including leap February`() {
        assertThat(UsagePeriod.Month(YearMonth.of(2028, 2)).buckets(now, athens)).hasSize(29)
        assertThat(UsagePeriod.Month(YearMonth.of(2026, 2)).buckets(now, athens)).hasSize(28)
        assertThat(UsagePeriod.Month(YearMonth.of(2026, 9)).buckets(now, athens)).hasSize(30)
    }

    @Test
    fun `month navigation crosses years`() {
        assertThat(UsagePeriod.Month(YearMonth.of(2026, 1)).previous())
            .isEqualTo(UsagePeriod.Month(YearMonth.of(2025, 12)))
        assertThat(UsagePeriod.Month(YearMonth.of(2026, 12)).next()).isEqualTo(UsagePeriod.Month(YearMonth.of(2027, 1)))
    }

    @Test
    fun `year has 12 monthly buckets and 366 days in a leap year`() {
        val leap = UsagePeriod.Year(2028)
        assertThat(leap.buckets(now, athens)).hasSize(12)
        assertThat(leap.buckets(now, athens).map { it.start.monthValue }).containsExactlyElementsIn(1..12).inOrder()
        val utc = ZoneId.of("UTC")
        assertThat(leap.range(now, utc).durationMillis).isEqualTo(366 * 24 * HOUR)
        assertThat(UsagePeriod.Year(2026).range(now, utc).durationMillis).isEqualTo(365 * 24 * HOUR)
    }

    @Test
    fun `calendar buckets add up to the range`() {
        listOf(
            UsagePeriod.Week.containing(today),
            UsagePeriod.Month(YearMonth.of(2026, 10)),
            UsagePeriod.Year(2026),
        ).forEach { period ->
            val range = period.range(now, athens)
            val buckets = period.buckets(now, athens)
            assertThat(buckets.first().fromMillis).isEqualTo(range.fromMillis)
            assertThat(buckets.last().toMillis).isEqualTo(range.toMillis)
            assertThat(buckets.sumOf { it.toMillis - it.fromMillis }).isEqualTo(range.durationMillis)
        }
    }

    // --- Current / anchor / factory ---------------------------------------------------------------------------------

    @Test
    fun `isCurrent and anchor`() {
        val month = UsagePeriod.Month(YearMonth.of(2026, 11))
        assertThat(month.isCurrent(today)).isTrue()
        assertThat(month.anchor(today)).isEqualTo(today)
        assertThat(month.previous().isCurrent(today)).isFalse()
        assertThat(month.previous().anchor(today)).isEqualTo(LocalDate.of(2026, 10, 1))
    }

    @Test
    fun `of builds the period containing the anchor`() {
        val anchor = LocalDate.of(2026, 9, 17)
        assertThat(UsagePeriod.of(PeriodKind.DAY, anchor)).isEqualTo(UsagePeriod.Day(anchor))
        assertThat(UsagePeriod.of(PeriodKind.WEEK, anchor)).isEqualTo(UsagePeriod.Week(LocalDate.of(2026, 9, 14)))
        assertThat(UsagePeriod.of(PeriodKind.MONTH, anchor)).isEqualTo(UsagePeriod.Month(YearMonth.of(2026, 9)))
        assertThat(UsagePeriod.of(PeriodKind.YEAR, anchor)).isEqualTo(UsagePeriod.Year(2026))
        assertThat(UsagePeriod.of(PeriodKind.LAST_48H, anchor)).isEqualTo(UsagePeriod.Rolling.Last48Hours)
        PeriodKind.entries.forEach { kind -> assertThat(UsagePeriod.of(kind, anchor).kind).isEqualTo(kind) }
    }

    @Test
    fun `range clips overlaps`() {
        val range = TimeRange(100, 200, today, today)
        assertThat(range.overlapMillis(50, 150)).isEqualTo(50)
        assertThat(range.overlapMillis(150, 250)).isEqualTo(50)
        assertThat(range.overlapMillis(0, 99)).isEqualTo(0)
        assertThat(range.overlapMillis(120, 130)).isEqualTo(10)
    }

    // --- Labels -----------------------------------------------------------------------------------------------------

    @Test
    fun `titles`() {
        val uk = Locale.UK
        assertThat(UsagePeriod.Day(today).title(today, uk)).isEqualTo("Today")
        assertThat(UsagePeriod.Day(today.minusDays(1)).title(today, uk)).isEqualTo("Yesterday")
        assertThat(UsagePeriod.Week.containing(LocalDate.of(2026, 11, 25)).title(today, uk))
            .isEqualTo("Week 48 · 23–29 Nov 2026")
        assertThat(UsagePeriod.Week.containing(today).title(today, uk)).isEqualTo("Week 49 · 30 Nov – 6 Dec 2026")
        assertThat(UsagePeriod.Week.containing(LocalDate.of(2026, 1, 1)).title(today, uk))
            .isEqualTo("Week 1 · 29 Dec 2025 – 4 Jan 2026")
        assertThat(
            UsagePeriod.Week.containing(LocalDate.of(2026, 1, 1)).shortTitle(today, uk),
        ).isEqualTo("Week 1, 2026")
        assertThat(UsagePeriod.Month(YearMonth.of(2026, 9)).title(today, Locale.ENGLISH)).isEqualTo("September 2026")
        assertThat(UsagePeriod.Year(2026).title(today, uk)).isEqualTo("2026")
        assertThat(UsagePeriod.Rolling.Last24Hours.title(today, uk)).isEqualTo("Last 24 hours")
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
