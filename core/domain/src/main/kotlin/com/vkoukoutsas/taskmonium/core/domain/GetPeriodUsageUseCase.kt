package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.BucketSize
import com.vkoukoutsas.taskmonium.core.model.BucketTotal
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.PeriodStats
import com.vkoukoutsas.taskmonium.core.model.PeriodUsage
import com.vkoukoutsas.taskmonium.core.model.RangeTotal
import com.vkoukoutsas.taskmonium.core.model.TimeBucket
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/**
 * Usage of any [UsagePeriod] (RANGE-03/06): apps, chart buckets and stats, for all apps or for one app.
 *
 * "Now" and the zone are read once per invocation: re-invoke with each new [ClockSnapshot] so rolling windows move
 * (the ViewModels do, via [ObserveClockUseCase]).
 */
class GetPeriodUsageUseCase @Inject constructor(
    private val usageRepository: UsageRepository,
    private val timeSource: TimeSource,
) {
    /**
     * @param packageName null = all non-hidden apps; otherwise only that app, even when it is hidden (App detail).
     * @param clock the snapshot every other query of the same render uses too (RANGE-13).
     */
    operator fun invoke(
        period: UsagePeriod,
        packageName: String? = null,
        clock: ClockSnapshot = ClockSnapshot(timeSource.nowMillis(), timeSource.zone()),
    ): Flow<PeriodUsage> {
        val now = clock.nowMillis
        val zone = clock.zone
        val range = period.range(now, zone)
        val previousRange = previousComparableRange(period, range, now, zone)

        val apps: Flow<List<AppUsage>> = if (packageName == null) {
            usageRepository.observeAppUsageInRange(range)
        } else {
            usageRepository.observeAppUsageInRange(range, includeExcluded = true)
                .map { list -> list.filter { it.app.packageName == packageName } }
        }
        val previousTotal: Flow<RangeTotal?> =
            previousRange?.let { usageRepository.observeTotalInRange(it, packageName) } ?: flowOf(null)

        return combine(
            apps,
            usageRepository.observeTotalInRange(range, packageName),
            previousTotal,
            observeBuckets(period, range, period.buckets(now, zone), now, packageName),
            usageRepository.observeFirstDay(),
        ) { appList, total, previous, buckets, firstDay ->
            val averageDays = averageDays(period, range, firstDay, today = localDate(now, zone))
            PeriodUsage(
                period = period,
                range = range,
                apps = appList,
                buckets = buckets,
                stats = PeriodStats(
                    totalMillis = total.foregroundMillis,
                    opens = total.sessionCount,
                    longestSessionMillis = total.longestSessionMillis,
                    dailyAverageMillis = averageDays.takeIf { it > 0 }?.let { total.foregroundMillis / it },
                    averageDays = averageDays,
                    previousTotalMillis = previous?.foregroundMillis?.takeIf { it > 0 },
                    isPartial = range.toMillis > now,
                ),
                firstRecordedDay = firstDay,
            )
        }
    }

    private fun observeBuckets(
        period: UsagePeriod,
        range: TimeRange,
        buckets: List<TimeBucket>,
        now: Long,
        packageName: String?,
    ): Flow<List<BucketTotal>> = when (period.bucketSize) {
        // Hourly: computed from the (few hundred) sessions of the range, clipped to each hour.
        BucketSize.HOUR -> usageRepository.observeSessionsInRange(range, packageName).map { sessions ->
            hourlyBuckets(buckets, sessions, now)
        }

        // Sessions are split at midnight, so per-day sums from SQL are exact for whole days.
        BucketSize.DAY -> {
            val days = if (packageName == null) {
                usageRepository.observeDayTotals(range.firstDay, range.lastDay)
            } else {
                usageRepository.observeAppDayTotals(packageName, range.firstDay, range.lastDay)
            }
            days.map { list ->
                val byDate = list.associateBy { it.date }
                buckets.map { b ->
                    val day = byDate[b.start.toLocalDate()]
                    BucketTotal(b, day?.foregroundMillis ?: 0, day?.sessionCount ?: 0, b.containsInstant(now))
                }
            }
        }

        BucketSize.MONTH -> usageRepository.observeMonthTotals(
            YearMonth.from(range.firstDay),
            YearMonth.from(range.lastDay),
            packageName,
        ).map { list ->
            val byMonth = list.associateBy { it.month }
            buckets.map { b ->
                val month = byMonth[YearMonth.from(b.start)]
                BucketTotal(b, month?.foregroundMillis ?: 0, month?.sessionCount ?: 0, b.containsInstant(now))
            }
        }
    }

    companion object {
        /** Each session's part inside each bucket; a session crossing an hour boundary counts in both hours. */
        fun hourlyBuckets(buckets: List<TimeBucket>, sessions: List<UsageSession>, now: Long): List<BucketTotal> =
            buckets.map { b ->
                val parts = sessions.map { (minOf(it.endMillis, b.toMillis) - maxOf(it.startMillis, b.fromMillis)) }
                    .filter { it > 0 }
                BucketTotal(b, parts.sum(), parts.size, b.containsInstant(now))
            }

        /**
         * The window to compare with (RANGE-06): the previous equivalent period; when the current one is partial,
         * only the same elapsed length of it ("this month so far vs the same number of days of last month").
         */
        fun previousComparableRange(period: UsagePeriod, range: TimeRange, now: Long, zone: ZoneId): TimeRange? {
            val previous: TimeRange = when (period) {
                is UsagePeriod.CalendarPeriod -> period.previous().range(now, zone)

                // The 7 calendar days before.
                UsagePeriod.Last7Days -> {
                    val first = range.firstDay.minusDays(7)
                    TimeRange(
                        first.atStartOfDay(zone).toInstant().toEpochMilli(),
                        range.fromMillis,
                        first,
                        range.firstDay.minusDays(1),
                    )
                }

                // The same length right before.
                is UsagePeriod.Rolling -> {
                    val from = range.fromMillis - range.durationMillis
                    TimeRange(from, range.fromMillis, localDate(from, zone), localDate(range.fromMillis - 1, zone))
                }
            }
            return previous.clipToElapsed(range, now, zone)
        }

        /** Shortens [this] to the part of [current] that has elapsed, when [current] is still running. */
        private fun TimeRange.clipToElapsed(current: TimeRange, now: Long, zone: ZoneId): TimeRange {
            if (current.toMillis <= now) return this
            val elapsed = (now - current.fromMillis).coerceAtLeast(0)
            val to = minOf(fromMillis + elapsed, toMillis)
            return TimeRange(fromMillis, to, firstDay, maxOf(firstDay, localDate(maxOf(to - 1, fromMillis), zone)))
        }

        /**
         * Days the daily average divides by: days of the period up to today (included) and not before the first
         * recorded day. 0 for Day / 24 h / 48 h (no average shown) and when nothing has been recorded.
         */
        fun averageDays(period: UsagePeriod, range: TimeRange, firstRecordedDay: LocalDate?, today: LocalDate): Int {
            val singleDayOrHours = period.kind in setOf(PeriodKind.DAY, PeriodKind.LAST_24H, PeriodKind.LAST_48H)
            if (singleDayOrHours || firstRecordedDay == null) return 0
            val from = maxOf(range.firstDay, firstRecordedDay)
            val to = minOf(range.lastDay, today)
            return if (to.isBefore(from)) 0 else (ChronoUnit.DAYS.between(from, to) + 1).toInt()
        }

        private fun localDate(millis: Long, zone: ZoneId): LocalDate =
            Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

        private fun TimeBucket.containsInstant(millis: Long): Boolean = millis in fromMillis until toMillis
    }
}
