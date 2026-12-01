package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.transformLatest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * One reading of the clock and zone. Everything that is computed together (period resolution, range, chart buckets,
 * session list, "today", staleness) uses the same snapshot, so a render never mixes two "nows" (RANGE-13).
 */
data class ClockSnapshot(val nowMillis: Long, val zone: ZoneId) {
    val today: LocalDate get() = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()

    /** First instant of the next local day, +1 ms so a wake-up lands after midnight. */
    fun millisUntilNextDay(): Long = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - nowMillis + 1
}

/**
 * The shared freshness signal for visible periods (RANGE-13), used by Today and App Detail.
 *
 * Emits a new [ClockSnapshot]:
 *  - when collection starts,
 *  - on every [ticks] emission (the screen resumed),
 *  - when a successful ingestion moves `lastRefreshedAt` (UI or worker),
 *  - at local midnight while collected, so a current Day becomes the new day without user action.
 * Never ticks per second. Explicit historical selections are unaffected: they don't depend on "now".
 *
 * ARCH-07: each emission re-subscribes every query below it, so it is not a cache-buster. After a write, Room
 * re-emits the changed tables on its own; screens tick only on resume.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ObserveClockUseCase @Inject constructor(
    private val usageRepository: UsageRepository,
    private val timeSource: TimeSource,
) {
    operator fun invoke(ticks: Flow<Unit> = emptyFlow()): Flow<ClockSnapshot> =
        merge(usageRepository.lastRefreshedAt.distinctUntilChanged().map { }, ticks)
            .transformLatest {
                var snapshot = snapshot()
                emit(snapshot)
                while (true) {
                    delay(snapshot.millisUntilNextDay())
                    val next = snapshot()
                    // The day didn't advance (clock set back): stop; the next resume or refresh restarts the timer.
                    if (!next.today.isAfter(snapshot.today)) break
                    snapshot = next
                    emit(snapshot)
                }
            }

    fun snapshot(): ClockSnapshot = ClockSnapshot(timeSource.nowMillis(), timeSource.zone())
}
