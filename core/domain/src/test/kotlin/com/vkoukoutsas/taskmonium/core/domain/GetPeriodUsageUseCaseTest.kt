package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.RetainedDailyTotal
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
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
    private val policies = TestTrackingPolicyRepository()
    private val useCase = GetPeriodUsageUseCase(usage, time, policies)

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
    fun `DNT-08 calendar periods fold Other into the total, the average and the day bars`() = runTest {
        usage.setFirstDay(today.minusDays(6))
        usage.setSessions(listOf(session("a", today, 9, 30)))
        policies.retained.value = listOf(
            RetainedDailyTotal("game", today, 20 * MIN, "Game"),
            RetainedDailyTotal("game", today.minusDays(1), 40 * MIN, "Game"),
            RetainedDailyTotal("chat", today.minusDays(1), 10 * MIN),
            RetainedDailyTotal("game", today.minusDays(9), 99 * MIN),
        )

        val week = useCase(UsagePeriod.Last7Days).first()
        assertThat(week.stats.totalMillis).isEqualTo(100 * MIN)
        assertThat(week.stats.opens).isEqualTo(1)
        assertThat(week.other.totalMillis).isEqualTo(70 * MIN)
        assertThat(week.other.apps.map { it.displayName }).containsExactly("Game", "chat").inOrder()
        assertThat(week.buckets.sumOf { it.foregroundMillis }).isEqualTo(100 * MIN)
        assertThat(week.buckets.last().foregroundMillis).isEqualTo(50 * MIN)
        assertThat(week.apps.map { it.app.packageName }).containsExactly("a")

        val day = useCase(UsagePeriod.Day(today)).first()
        assertThat(day.stats.totalMillis).isEqualTo(50 * MIN)
        assertThat(day.buckets.sumOf { it.foregroundMillis }).isEqualTo(30 * MIN) // no hourly bars for Other
        assertThat(useCase(UsagePeriod.Day(today), packageName = "a").first().other.isEmpty).isTrue()
    }

    @Test
    fun `TRK-06 unlocks are counted by instant in the period, not for one app`() = runTest {
        usage.unlocks.value =
            listOf(millis(today.atTime(8, 0)), millis(today.atTime(14, 59)), millis(today.atTime(15, 1)))
        assertThat(useCase(UsagePeriod.Day(today)).first().unlocks).isEqualTo(3)
        assertThat(useCase(UsagePeriod.Day(today.minusDays(1))).first().unlocks).isEqualTo(0)
        assertThat(useCase(UsagePeriod.Day(today), packageName = "a").first().unlocks).isNull()
    }

    @Test
    fun `DATA-10 the device filter picks whose sessions count, Other and unlocks stay this phone's`() = runTest {
        usage.setSessions(listOf(session("a", today, 9, 30)))
        usage.deviceSessions.value = mapOf("tablet" to listOf(session("b", today, 10, 20)))
        usage.unlocks.value = listOf(millis(today.atTime(8, 0)))
        policies.retained.value = listOf(RetainedDailyTotal("game", today, 5 * MIN))
        val day = UsagePeriod.Day(today)

        val mine = useCase(day).first()
        assertThat(mine.stats.totalMillis).isEqualTo(35 * MIN)
        assertThat(mine.unlocks).isEqualTo(1)

        val all = useCase(day, devices = DeviceFilter.AllDevices).first()
        assertThat(all.apps.map { it.app.packageName }).containsExactly("a", "b").inOrder()
        assertThat(all.stats.totalMillis).isEqualTo(55 * MIN)
        assertThat(all.buckets.sumOf { it.foregroundMillis }).isEqualTo(50 * MIN) // hours get no Other (DNT-08)

        val tablet = useCase(day, devices = DeviceFilter.Device("tablet")).first()
        assertThat(tablet.apps.map { it.app.packageName }).containsExactly("b")
        assertThat(tablet.stats.totalMillis).isEqualTo(20 * MIN)
        assertThat(tablet.other.isEmpty).isTrue()
        assertThat(tablet.unlocks).isNull()
    }

    @Test
    fun `DNT-10 rolling windows keep the tracked numbers exact and show Other apart`() = runTest {
        usage.setSessions(listOf(session("a", today, 9, 30)))
        policies.retained.value = listOf(
            RetainedDailyTotal("game", today, 20 * MIN),
            RetainedDailyTotal("game", today.minusDays(1), 40 * MIN),
        )
        val result = useCase(UsagePeriod.Rolling.Last24Hours).first()
        assertThat(result.stats.totalMillis).isEqualTo(30 * MIN)
        assertThat(result.buckets.sumOf { it.foregroundMillis }).isEqualTo(30 * MIN)
        assertThat(result.other.isApproximate).isTrue()
        assertThat(result.other.totalMillis).isEqualTo(60 * MIN) // the whole recorded days the window touches
    }

    @Test
    fun `a session crossing an hour counts in both hourly buckets`() {
        val period = UsagePeriod.Day(today)
        val buckets = period.buckets(now, zone)
        val s = UsageSession("a", millis(today.atTime(9, 50)), millis(today.atTime(10, 10)), today)
        val totals = GetPeriodUsageUseCase.clippedBuckets(buckets, listOf(s), now)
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

    // ---- RANGE-11: viewing-zone date ownership ----

    @Test
    fun `after travel a session lands on its viewing-zone day and the bars add up to the total`() = runTest {
        // Recorded in Berlin on Monday 23 Nov at 23:30-23:50 (day_epoch = Monday). Viewed later from Athens (+1 h).
        val berlin = ZoneId.of("Europe/Berlin")
        val athens = ZoneId.of("Europe/Athens")
        val monday = LocalDate.of(2026, 11, 23)
        val start = monday.atTime(23, 30).atZone(berlin).toInstant().toEpochMilli()
        usage.setFirstDay(LocalDate.of(2026, 11, 1))
        usage.setSessions(listOf(UsageSession("a", start, start + 20 * MIN, monday)))
        val inAthens = GetPeriodUsageUseCase(usage, time, TestTrackingPolicyRepository())
        val week48 = UsagePeriod.Week.containing(monday)

        val result = inAthens(week48, clock = ClockSnapshot(now, athens)).first()

        assertThat(result.stats.totalMillis).isEqualTo(20 * MIN)
        assertThat(result.buckets.map { it.foregroundMillis })
            .containsExactly(0L, 20 * MIN, 0L, 0L, 0L, 0L, 0L).inOrder() // Tuesday 00:30 in Athens
        assertThat(result.buckets.sumOf { it.foregroundMillis }).isEqualTo(result.stats.totalMillis)
    }

    @Test
    fun `month bars of a year are clipped in the viewing zone`() = runTest {
        // 31 Mar 23:30-1 Apr 00:30 UTC, stored as two midnight pieces; viewed in UTC both months get 30 min.
        val mar31 = LocalDate.of(2026, 3, 31)
        val midnight = millis(LocalDate.of(2026, 4, 1).atStartOfDay())
        usage.setSessions(
            listOf(
                UsageSession("a", midnight - 30 * MIN, midnight, mar31),
                UsageSession("a", midnight, midnight + 30 * MIN, mar31.plusDays(1)),
            ),
        )
        val result = useCase(UsagePeriod.Year(2026)).first()
        assertThat(result.buckets[2].foregroundMillis).isEqualTo(30 * MIN)
        assertThat(result.buckets[3].foregroundMillis).isEqualTo(30 * MIN)
        assertThat(result.buckets[3].sessionCount).isEqualTo(0) // the April piece continues March's session
        assertThat(result.stats.opens).isEqualTo(1)
    }

    // ---- RANGE-12: opens ----

    @Test
    fun `a session split at midnight is one open, counted where it started`() = runTest {
        val monday = LocalDate.of(2026, 11, 23)
        val midnight = millis(monday.plusDays(1).atStartOfDay())
        usage.setSessions(
            listOf(
                UsageSession("a", midnight - 10 * MIN, midnight, monday),
                UsageSession("a", midnight, midnight + 10 * MIN, monday.plusDays(1)),
            ),
        )
        val week = useCase(UsagePeriod.Week.containing(monday)).first()
        assertThat(week.stats.opens).isEqualTo(1)
        assertThat(week.buckets.map { it.sessionCount }).containsExactly(1, 0, 0, 0, 0, 0, 0).inOrder()
        assertThat(week.apps.single().sessionCount).isEqualTo(1)

        val tuesday = useCase(UsagePeriod.Day(monday.plusDays(1))).first()
        assertThat(tuesday.stats.totalMillis).isEqualTo(10 * MIN) // the time counts...
        assertThat(tuesday.stats.opens).isEqualTo(0) // ...but it was opened on Monday
        assertThat(tuesday.buckets.sumOf { it.sessionCount }).isEqualTo(0)
    }

    // ---- RANGE-12: average and comparison ----

    @Test
    fun `days without usage count as zero in the average`() = runTest {
        usage.setFirstDay(LocalDate.of(2026, 11, 23))
        usage.setSessions(listOf(session("a", LocalDate.of(2026, 11, 24), 10, 70)))
        val week48 = UsagePeriod.Week.containing(LocalDate.of(2026, 11, 24))
        val stats = useCase(week48).first().stats
        assertThat(stats.averageDays).isEqualTo(7)
        assertThat(stats.dailyAverageMillis).isEqualTo(10 * MIN)
    }

    @Test
    fun `a month compares per-day averages, so a shorter previous month is fair`() = runTest {
        // March 2027 so far (30 days, 15:00 on the 30th) vs all of February 2027 (28 days).
        val march30 = LocalDate.of(2027, 3, 30)
        val clock = ClockSnapshot(millis(march30.atTime(15, 0)), zone)
        usage.setFirstDay(LocalDate.of(2027, 1, 1))
        usage.setSessions(
            (1..28).map { session("a", LocalDate.of(2027, 2, it), 10, 60) } + // 1 h/day in February
                (1..30).map { session("a", LocalDate.of(2027, 3, it), 10, 60) }, // 1 h/day in March
        )
        val stats = useCase(UsagePeriod.Month(YearMonth.of(2027, 3)), clock = clock).first().stats
        assertThat(stats.isPerDayChange).isTrue()
        assertThat(stats.dailyAverageMillis).isEqualTo(HOUR)
        assertThat(stats.previousDailyAverageMillis).isEqualTo(HOUR)
        assertThat(stats.changeFraction).isWithin(0.001).of(0.0) // totals would say +7 %
    }

    @Test
    fun `a partly tracked previous week is averaged over its tracked days only`() = runTest {
        usage.setFirstDay(LocalDate.of(2026, 11, 20)) // Friday of week 47
        usage.setSessions(
            listOf(LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 22))
                .map { session("a", it, 10, 60) } + // 3 h over the 3 tracked days of week 47
                (23..29).map { session("a", LocalDate.of(2026, 11, it), 10, 60) }, // 7 h in week 48
        )
        val stats = useCase(UsagePeriod.Week.containing(LocalDate.of(2026, 11, 24))).first().stats
        assertThat(stats.previousDailyAverageMillis).isEqualTo(HOUR)
        assertThat(stats.changeFraction).isWithin(0.001).of(0.0)
    }

    @Test
    fun `a day compares totals, but not with a day before tracking started`() = runTest {
        usage.setSessions(listOf(session("a", today.minusDays(1), 10, 60), session("a", today, 10, 30)))
        usage.setFirstDay(today.minusDays(1))
        val tracked = useCase(UsagePeriod.Day(today)).first().stats
        assertThat(tracked.isPerDayChange).isFalse()
        assertThat(tracked.changeFraction).isWithin(0.001).of(-0.5)

        usage.setFirstDay(today) // yesterday's window starts before tracking: no comparison
        assertThat(useCase(UsagePeriod.Day(today)).first().stats.changeFraction).isNull()
    }

    private companion object {
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
    }
}
