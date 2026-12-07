package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class GetFitnessSummaryUseCaseTest {
    private val zone = ZoneId.of("UTC")
    private val fitness = TestFitnessRepository()
    private val useCase = GetFitnessSummaryUseCase(fitness)

    private fun millis(dateTime: LocalDateTime) = dateTime.atZone(zone).toInstant().toEpochMilli()

    private fun steps(day: LocalDate, hour: Int, count: Double) =
        FitnessHour(FitnessMetric.STEPS, millis(day.atTime(hour, 0)), count)

    @Test
    fun `empty current hours yield null stepsDailyAverage and null stepsChange instead of minus 100 percent`() =
        runTest {
            val today = LocalDate.of(2026, 12, 2) // Wednesday of week 49 (Nov 30 – Dec 6)
            val clock = ClockSnapshot(millis(today.atTime(15, 0)), zone)
            // Previous week has steps, current week has none yet.
            fitness.setHours(listOf(steps(LocalDate.of(2026, 11, 23), 9, 6_000.0)))

            val summary = useCase(UsagePeriod.Week.containing(today), clock).first()

            assertThat(summary.steps).isNull()
            assertThat(summary.stepsDailyAverage).isNull()
            assertThat(summary.previousStepsDailyAverage).isEqualTo(2_000L)
            assertThat(summary.stepsChange).isNull()
        }

    @Test
    fun `partial current period clips previous comparison range to elapsed time`() = runTest {
        val today = LocalDate.of(2026, 12, 2) // Wednesday 15:00 (2d 15h into week 49)
        val clock = ClockSnapshot(millis(today.atTime(15, 0)), zone)
        fitness.setHours(
            listOf(
                // Previous week (Nov 23 – Nov 29): 3,000/day up to Wed Nov 25 15:00, plus later hours that must clip.
                steps(LocalDate.of(2026, 11, 23), 9, 3_000.0),
                steps(LocalDate.of(2026, 11, 24), 9, 3_000.0),
                steps(LocalDate.of(2026, 11, 25), 9, 3_000.0),
                steps(LocalDate.of(2026, 11, 25), 16, 9_000.0),
                steps(LocalDate.of(2026, 11, 26), 9, 12_000.0),
                // Current week (Nov 30 – Dec 2): 3,000/day.
                steps(LocalDate.of(2026, 11, 30), 9, 3_000.0),
                steps(LocalDate.of(2026, 12, 1), 9, 3_000.0),
                steps(today, 9, 3_000.0),
            ),
        )

        val summary = useCase(UsagePeriod.Week.containing(today), clock).first()

        assertThat(summary.stepsDailyAverage).isEqualTo(3_000L)
        assertThat(summary.previousStepsDailyAverage).isEqualTo(3_000L)
        assertThat(summary.stepsChange).isWithin(0.001).of(0.0)
    }

    @Test
    fun `previousRange clips partial months and last 7 days, leaving past periods whole`() {
        val nov10 = LocalDate.of(2026, 11, 10)
        val clock = ClockSnapshot(millis(nov10.atTime(15, 0)), zone)

        val month = UsagePeriod.Month(YearMonth.of(2026, 11))
        val prevMonth = GetFitnessSummaryUseCase.previousRange(
            month,
            month.range(clock.nowMillis, zone),
            clock,
        )!!
        assertThat(prevMonth.fromMillis).isEqualTo(millis(LocalDate.of(2026, 10, 1).atStartOfDay()))
        assertThat(prevMonth.toMillis).isEqualTo(millis(LocalDate.of(2026, 10, 10).atTime(15, 0)))
        assertThat(prevMonth.lastDay).isEqualTo(LocalDate.of(2026, 10, 10))

        val prev7d = GetFitnessSummaryUseCase.previousRange(
            UsagePeriod.Last7Days,
            UsagePeriod.Last7Days.range(clock.nowMillis, zone),
            clock,
        )!!
        assertThat(prev7d.firstDay).isEqualTo(nov10.minusDays(13))
        assertThat(prev7d.lastDay).isEqualTo(nov10.minusDays(7))
        assertThat(prev7d.toMillis).isEqualTo(millis(nov10.minusDays(7).atTime(15, 0)))

        val pastWeek = UsagePeriod.Week.containing(LocalDate.of(2026, 10, 20))
        val prevPastWeek = GetFitnessSummaryUseCase.previousRange(
            pastWeek,
            pastWeek.range(clock.nowMillis, zone),
            clock,
        )!!
        assertThat(prevPastWeek.firstDay).isEqualTo(LocalDate.of(2026, 10, 12))
        assertThat(prevPastWeek.lastDay).isEqualTo(LocalDate.of(2026, 10, 18))
        assertThat(prevPastWeek.toMillis).isEqualTo(millis(LocalDate.of(2026, 10, 19).atStartOfDay()))
    }
}
