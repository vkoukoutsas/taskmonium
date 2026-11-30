package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class GetPeriodUsageUseCaseTest {
    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 11, 30) // Monday
    private val now = millis(today.atTime(15, 0))
    private val time = object : TimeSource {
        override fun nowMillis() = now
        override fun zone(): ZoneId = zone
    }
    private val usage = TestUsageRepository()
    private val useCase = GetPeriodUsageUseCase(usage, time)

    private fun millis(dateTime: LocalDateTime) = dateTime.atZone(zone).toInstant().toEpochMilli()

    /** A session of [minutes] starting at [hour]:00 on [day]. */
    private fun session(pkg: String, day: LocalDate, hour: Int, minutes: Int): UsageSession {
        val start = millis(day.atTime(hour, 0))
        return UsageSession(pkg, start, start + minutes * MIN, day)
    }

    @Test
    fun `rolling 24h clips the session crossing the window start and fills hourly buckets`() = runTest {
        val yesterday = today.minusDays(1)
        usage.setSessions(
            listOf(
                // 14:30-15:30 yesterday: only 15:00-15:30 is inside the window
                UsageSession("a", millis(yesterday.atTime(14, 30)), millis(yesterday.atTime(15, 30)), yesterday),
                session("a", today, 9, 20),
            ),
        )
        val result = useCase(UsagePeriod.Rolling.Last24Hours).first()
        assertThat(result.stats.totalMillis).isEqualTo(50 * MIN)
        assertThat(result.buckets).hasSize(24)
        assertThat(result.buckets.first().foregroundMillis).isEqualTo(30 * MIN)
        assertThat(result.buckets.sumOf { it.foregroundMillis }).isEqualTo(50 * MIN)
        assertThat(result.stats.dailyAverageMillis).isNull()
        assertThat(result.stats.isPartial).isFalse()
    }

    @Test
    fun `a session crossing an hour counts in both hourly buckets`() {
        val period = UsagePeriod.Day(today)
        val buckets = period.buckets(now, zone)
        val s = UsageSession("a", millis(today.atTime(9, 50)), millis(today.atTime(10, 10)), today)
        val totals = GetPeriodUsageUseCase.hourlyBuckets(buckets, listOf(s), now)
        assertThat(totals[9].foregroundMillis).isEqualTo(10 * MIN)
        assertThat(totals[10].foregroundMillis).isEqualTo(10 * MIN)
        assertThat(totals[15].isCurrent).isTrue()
        assertThat(totals.count { it.isCurrent }).isEqualTo(1)
    }

    @Test
    fun `current month averages over the days so far since tracking started`() = runTest {
        usage.setFirstDay(LocalDate.of(2026, 11, 21))
        usage.setSessions((21..30).map { session("a", LocalDate.of(2026, 11, it), 10, 60) })
        val result = useCase(UsagePeriod.Month(YearMonth.of(2026, 11))).first()
        assertThat(result.stats.totalMillis).isEqualTo(10 * HOUR)
        assertThat(result.stats.averageDays).isEqualTo(10) // 21..30 Nov, not 30
        assertThat(result.stats.dailyAverageMillis).isEqualTo(HOUR)
        assertThat(result.stats.isPartial).isTrue()
        assertThat(result.buckets).hasSize(30)
        assertThat(result.buckets.last().isCurrent).isTrue()
    }

    @Test
    fun `past week compares with the week before`() = runTest {
        usage.setFirstDay(LocalDate.of(2026, 11, 1))
        usage.setSessions(
            listOf(
                session("a", LocalDate.of(2026, 11, 17), 10, 120), // week 47
                session("a", LocalDate.of(2026, 11, 24), 10, 60), // week 48
            ),
        )
        val week48 = UsagePeriod.Week.containing(LocalDate.of(2026, 11, 24))
        val result = useCase(week48).first()
        assertThat(result.stats.totalMillis).isEqualTo(HOUR)
        assertThat(result.stats.previousTotalMillis).isEqualTo(2 * HOUR)
        assertThat(result.stats.changeFraction).isWithin(0.001).of(-0.5)
        assertThat(result.stats.isPartial).isFalse()
        assertThat(result.stats.averageDays).isEqualTo(7)
        assertThat(
            result.buckets.map {
                it.foregroundMillis
            },
        ).containsExactly(0L, 60 * MIN, 0L, 0L, 0L, 0L, 0L).inOrder()
    }

    @Test
    fun `no previous data hides the change`() = runTest {
        usage.setFirstDay(today)
        usage.setSessions(listOf(session("a", today, 10, 30)))
        val stats = useCase(UsagePeriod.Day(today)).first().stats
        assertThat(stats.previousTotalMillis).isNull()
        assertThat(stats.changeFraction).isNull()
    }

    @Test
    fun `partial period compares with the same elapsed part of the previous one`() {
        val month = UsagePeriod.Month(YearMonth.of(2026, 11))
        val previous = GetPeriodUsageUseCase.previousComparableRange(month, month.range(now, zone), now, zone)!!
        assertThat(previous.fromMillis).isEqualTo(millis(LocalDate.of(2026, 10, 1).atStartOfDay()))
        // 29 days 15 h elapsed in November -> 1 Oct + 29 d 15 h = 30 Oct 15:00
        assertThat(previous.toMillis).isEqualTo(millis(LocalDate.of(2026, 10, 30).atTime(15, 0)))
        assertThat(previous.lastDay).isEqualTo(LocalDate.of(2026, 10, 30))
    }

    @Test
    fun `last 7 days compares with the 7 calendar days before`() {
        val range = UsagePeriod.Last7Days.range(now, zone)
        val previous = GetPeriodUsageUseCase.previousComparableRange(UsagePeriod.Last7Days, range, now, zone)!!
        assertThat(previous.firstDay).isEqualTo(today.minusDays(13))
        assertThat(previous.fromMillis).isEqualTo(millis(today.minusDays(13).atStartOfDay()))
    }

    @Test
    fun `days before tracking started are excluded from the average`() {
        val week = UsagePeriod.Week.containing(today)
        val days = GetPeriodUsageUseCase.averageDays(
            week,
            week.range(now, zone),
            firstRecordedDay = today,
            today = today,
        )
        assertThat(days).isEqualTo(1)
        assertThat(GetPeriodUsageUseCase.averageDays(week, week.range(now, zone), null, today)).isEqualTo(0)
    }

    @Test
    fun `one app only, even when hidden`() = runTest {
        usage.setApps(listOf(TrackedApp("hidden", "Hidden", isExcluded = true)))
        usage.setSessions(listOf(session("hidden", today, 10, 30), session("b", today, 11, 10)))
        val all = useCase(UsagePeriod.Day(today)).first()
        assertThat(all.apps.map { it.app.packageName }).containsExactly("b")
        assertThat(all.stats.totalMillis).isEqualTo(10 * MIN)
        val one = useCase(UsagePeriod.Day(today), packageName = "hidden").first()
        assertThat(one.apps.single().app.packageName).isEqualTo("hidden")
        assertThat(one.stats.totalMillis).isEqualTo(30 * MIN)
        assertThat(one.stats.longestSessionMillis).isEqualTo(30 * MIN)
    }

    @Test
    fun `year has 12 monthly buckets`() = runTest {
        usage.setSessions(listOf(session("a", LocalDate.of(2026, 3, 5), 10, 30)))
        val result = useCase(UsagePeriod.Year(2026)).first()
        assertThat(result.buckets).hasSize(12)
        assertThat(result.buckets[2].foregroundMillis).isEqualTo(30 * MIN)
        assertThat(result.buckets[10].isCurrent).isTrue()
    }

    private companion object {
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
    }
}
