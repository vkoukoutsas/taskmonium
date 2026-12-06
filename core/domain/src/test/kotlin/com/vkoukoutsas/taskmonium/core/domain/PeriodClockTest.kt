package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** ARCH-07: date-only screens skip clock readings that change nothing for the shown period. */
class PeriodClockTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val day = LocalDate.of(2026, 12, 6)
    private val today = UsagePeriod.Day(day)

    private fun at(hour: Int, zone: ZoneId = berlin, date: LocalDate = day) =
        ClockSnapshot(date.atTime(LocalTime.of(hour, 0)).atZone(zone).toInstant().toEpochMilli(), zone)

    @Test
    fun `a calendar period ignores a new reading on the same day`() = runTest {
        val emitted = flowOf(today to at(9), today to at(14), today to at(23)).distinctByDate().toList()
        assertThat(emitted.map { it.second }).containsExactly(at(9))
    }

    @Test
    fun `a new day, a new zone or a new period passes`() = runTest {
        val tomorrow = at(0, date = day.plusDays(1))
        val tokyo = at(14, zone = ZoneId.of("Asia/Tokyo"))
        val week = UsagePeriod.Last7Days
        val emitted = flowOf(
            today to at(9),
            today to tomorrow,
            today to tokyo,
            week to tokyo,
        ).distinctByDate().toList()
        assertThat(emitted).hasSize(4)
    }

    @Test
    fun `a rolling window takes every reading, since it ends now`() = runTest {
        val rolling = UsagePeriod.Rolling.Last24Hours
        val emitted = flowOf(rolling to at(9), rolling to at(10), rolling to at(10)).distinctByDate().toList()
        assertThat(emitted).hasSize(2) // equal pairs are still dropped
        assertThat(sameForPeriod(rolling, at(9), at(10))).isFalse()
        assertThat(sameForPeriod(today, at(9), at(10))).isTrue()
    }
}
