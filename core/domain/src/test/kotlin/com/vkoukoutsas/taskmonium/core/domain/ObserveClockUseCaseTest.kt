package com.vkoukoutsas.taskmonium.core.domain

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** RANGE-13: when visible periods re-read the clock. Virtual time drives both the fake clock and `delay`. */
@OptIn(ExperimentalCoroutinesApi::class) // virtual time: testScheduler.currentTime, advanceTimeBy
class ObserveClockUseCaseTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 11, 30)
    private val usage = TestUsageRepository()
    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private fun at(date: LocalDate, hour: Int, minute: Int = 0) =
        date.atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

    /** Wall clock = start + virtual time elapsed in this test, like a real phone that keeps running. */
    private fun TestScope.clockFrom(start: Long) = object : TimeSource {
        override fun nowMillis() = start + testScheduler.currentTime
        override fun zone(): ZoneId = this@ObserveClockUseCaseTest.zone
    }

    @Test
    fun `emits a snapshot on start and on every tick`() = runTest {
        val clock = ObserveClockUseCase(usage, clockFrom(at(today, 15)))
        clock(ticks).test {
            assertThat(awaitItem().nowMillis).isEqualTo(at(today, 15))
            advanceTimeBy(30 * MIN)
            ticks.emit(Unit) // screen resumed
            assertThat(awaitItem().nowMillis).isEqualTo(at(today, 15, 30))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a successful ingestion, also by the worker, re-reads the clock`() = runTest {
        val clock = ObserveClockUseCase(usage, clockFrom(at(today, 15)))
        clock(ticks).test {
            awaitItem()
            advanceTimeBy(60 * MIN)
            usage.setLastRefreshedAt(at(today, 16))
            assertThat(awaitItem().nowMillis).isEqualTo(at(today, 16))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `rolls over to the next day at local midnight without any tick`() = runTest {
        val clock = ObserveClockUseCase(usage, clockFrom(at(today, 23, 50)))
        clock(ticks).test {
            assertThat(awaitItem().today).isEqualTo(today)
            advanceTimeBy(9 * MIN)
            expectNoEvents()
            advanceTimeBy(2 * MIN)
            assertThat(awaitItem().today).isEqualTo(today.plusDays(1))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a 23 hour DST day still rolls over at its midnight`() = runTest {
        val springForward = LocalDate.of(2027, 3, 28) // Europe/Berlin: 02:00 -> 03:00
        val clock = ObserveClockUseCase(usage, clockFrom(at(springForward, 0, 0)))
        clock(ticks).test {
            assertThat(awaitItem().today).isEqualTo(springForward)
            advanceTimeBy(23 * 60 * MIN + 2) // the timer is due 1 ms after midnight
            assertThat(awaitItem().today).isEqualTo(springForward.plusDays(1))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a clock that doesn't advance stops the midnight timer instead of spinning`() = runTest {
        val frozen = object : TimeSource {
            override fun nowMillis() = at(today, 15)
            override fun zone(): ZoneId = zone
        }
        ObserveClockUseCase(usage, frozen)(ticks).test {
            awaitItem()
            advanceTimeBy(3 * 24 * 60 * MIN)
            expectNoEvents()
            ticks.emit(Unit) // the next resume restarts it
            awaitItem()
            cancelAndIgnoreRemainingEvents()
        }
    }

    private companion object {
        const val MIN = 60_000L
    }
}
