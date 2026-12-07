package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.TrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.BucketSize
import com.vkoukoutsas.taskmonium.core.model.BucketTotal
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.OtherUsage
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.PeriodStats
import com.vkoukoutsas.taskmonium.core.model.PeriodUsage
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
 * Usage of any [UsagePeriod] (RANGE-03/06/11/12): apps, chart buckets and stats, for all apps or for one app.
 *
 * Everything is placed by exact time in the viewing zone (RANGE-11): header, app list and every bar use the same
 * clipped instants, so the bars add up to the total even after a time-zone change. The stored recording-zone date
 * isn't used here.
 *
 * "Now" and the zone are read once per invocation: re-invoke with each new [ClockSnapshot] so rolling windows move
 * (the ViewModels do, via [ObserveClockUseCase]).
 */
class GetPeriodUsageUseCase @Inject constructor(
    private val usageRepository: UsageRepository,
    private val timeSource: TimeSource,
    private val trackingPolicies: TrackingPolicyRepository,
) {
    /**
     * @param packageName null = all non-hidden apps; otherwise only that app, even when it is hidden (App detail).
     * @param clock the snapshot every other query of the same render uses too (RANGE-13).
     * @param devices DATA-10: whose sessions count. Kept "Other" totals and unlocks are this phone's only.
     */
    operator fun invoke(
        period: UsagePeriod,
        packageName: String? = null,
        clock: ClockSnapshot = ClockSnapshot(timeSource.nowMillis(), timeSource.zone()),
        devices: DeviceFilter = DeviceFilter.ThisPhone,
    ): Flow<PeriodUsage> {
        val now = clock.nowMillis
        val zone = clock.zone
        val range = period.range(now, zone)
        val previousRange = previousComparableRange(period, range, now, zone)

        val apps: Flow<List<AppUsage>> = if (packageName == null) {
            usageRepository.observeAppUsageInRange(range, devices = devices)
        } else {
            usageRepository.observeAppUsageInRange(range, includeExcluded = true, devices = devices)
                .map { list -> list.filter { it.app.packageName == packageName } }
        }
        val other = observeOther(
            period,
            range,
            previousRange,
            forAllApps =
            packageName == null && devices.includesThisPhone,
        )
        val previousTotal: Flow<Long?> = combine(
            previousRange?.let { usageRepository.observeTotalInRange(it, packageName, devices) } ?: flowOf(null),
            other.previousMillis,
        ) { tracked, previousOther -> tracked?.let { it.foregroundMillis + previousOther } }

        return combine(
            apps,
            combine(
                usageRepository.observeTotalInRange(range, packageName, devices),
                other.current,
                observeUnlocks(range, forAllApps = packageName == null && devices.includesThisPhone),
                ::Triple,
            ),
            previousTotal,
            observeBuckets(period, range, period.buckets(now, zone), now, BucketQuery(zone, packageName, devices)),
            usageRepository.observeFirstDay(devices),
        ) { appList, (total, otherUsage, unlocks), previous, buckets, firstDay ->
            // DNT-08: calendar totals include Other; DNT-10: rolling windows keep it apart (approximate).
            val folded = if (otherUsage.isApproximate) 0 else otherUsage.totalMillis
            val totalMillis = total.foregroundMillis + folded
            val averageDays = averageDays(period, range, firstDay, today = localDate(now, zone))
            val dailyAverage = averageDays.takeIf { it > 0 }?.let { totalMillis / it }
            val basis = previousBasis(period, previousRange, previous, firstDay, zone)
            PeriodUsage(
                period = period,
                range = range,
                apps = appList,
                buckets = if (otherUsage.isApproximate) buckets else withOther(buckets, otherUsage, period.bucketSize),
                stats = PeriodStats(
                    totalMillis = totalMillis,
                    opens = total.sessionCount,
                    longestSessionMillis = total.longestSessionMillis,
                    dailyAverageMillis = dailyAverage,
                    averageDays = averageDays,
                    previousTotalMillis = basis.totalMillis,
                    isPartial = range.toMillis > now,
                    previousDailyAverageMillis = basis.dailyAverageMillis,
                ),
                firstRecordedDay = firstDay,
                other = otherUsage,
                unlocks = unlocks,
            )
        }
    }

    /** TRK-06: this phone's unlocks, for all apps only. */
    private fun observeUnlocks(range: TimeRange, forAllApps: Boolean): Flow<Int?> =
        if (forAllApps) usageRepository.observeUnlocks(range) else flowOf(null)

    private class OtherFlows(val current: Flow<OtherUsage>, val previousMillis: Flow<Long>)

    /**
     * DNT-08 / DNT-10: Other of the period's recorded days and of the comparison's; none for one app or for another
     * phone alone (DATA-10).
     */
    private fun observeOther(
        period: UsagePeriod,
        range: TimeRange,
        previousRange: TimeRange?,
        forAllApps: Boolean,
    ): OtherFlows {
        if (!forAllApps) return OtherFlows(flowOf(OtherUsage.NONE), flowOf(0L))
        val rolling = period is UsagePeriod.Rolling
        val current = trackingPolicies.observeRetainedTotals(range.firstDay, range.lastDay)
            .map { OtherUsage.of(it, isApproximate = rolling) }
        val previous = if (rolling || previousRange == null) {
            flowOf(0L)
        } else {
            trackingPolicies.observeRetainedTotals(previousRange.firstDay, previousRange.lastDay)
                .map { rows -> rows.sumOf { it.foregroundMillis } }
        }
        return OtherFlows(current, previous)
    }

    private class BucketQuery(val zone: ZoneId, val packageName: String?, val devices: DeviceFilter)

    private fun observeBuckets(
        period: UsagePeriod,
        range: TimeRange,
        buckets: List<TimeBucket>,
        now: Long,
        query: BucketQuery,
    ): Flow<List<BucketTotal>> = when (period.bucketSize) {
        // Hours and days (≤ 31 days, a few thousand sessions): clipped in Kotlin. The window starts 1 ms early so the
        // piece a session continues from is loaded too, which tells real starts from midnight continuations.
        BucketSize.HOUR, BucketSize.DAY ->
            usageRepository
                .observeSessionsInRange(range.copy(fromMillis = range.fromMillis - 1), query.packageName, query.devices)
                .map { sessions -> clippedBuckets(buckets, sessions, now) }

        // Year: one clipped SQL total per month (12 small indexed queries) instead of loading a year of sessions.
        BucketSize.MONTH -> combine(
            buckets.map { b ->
                usageRepository.observeTotalInRange(b.toRange(query.zone), query.packageName, query.devices).map { t ->
                    BucketTotal(b, t.foregroundMillis, t.sessionCount, b.containsInstant(now))
                }
            },
        ) { it.toList() }
    }

    /** Comparison basis (RANGE-12): per-day average for 7 d / Week / Month / Year, total for Day / 24 h / 48 h. */
    data class PreviousBasis(val totalMillis: Long?, val dailyAverageMillis: Long?) {
        companion object {
            val NONE = PreviousBasis(null, null)
        }
    }

    companion object {
        /**
         * Each session's part inside each bucket (a session crossing a boundary counts in both), and opens = genuine
         * starts inside the bucket (RANGE-12). [sessions] may include pieces just before the buckets: they add no
         * time, but mark their continuation as not being a start.
         */
        fun clippedBuckets(buckets: List<TimeBucket>, sessions: List<UsageSession>, now: Long): List<BucketTotal> {
            val starts = genuineStarts(sessions)
            return buckets.map { b ->
                val millis = sessions.sumOf {
                    (minOf(it.endMillis, b.toMillis) - maxOf(it.startMillis, b.fromMillis)).coerceAtLeast(0)
                }
                val opens = starts.count { it.startMillis >= b.fromMillis && it.startMillis < b.toMillis }
                BucketTotal(b, millis, opens, b.containsInstant(now))
            }
        }

        /** DNT-08: Other's whole recorded days added to day and month bars; hours get none (no time of day). */
        fun withOther(buckets: List<BucketTotal>, other: OtherUsage, size: BucketSize): List<BucketTotal> {
            if (other.isEmpty) return buckets
            return when (size) {
                BucketSize.HOUR -> buckets

                BucketSize.DAY -> buckets.map { b ->
                    b.copy(foregroundMillis = b.foregroundMillis + (other.byDay[b.bucket.start.toLocalDate()] ?: 0))
                }

                BucketSize.MONTH -> buckets.map { b ->
                    val month = YearMonth.from(b.bucket.start)
                    val extra = other.byDay.entries.filter { YearMonth.from(it.key) == month }.sumOf { it.value }
                    b.copy(foregroundMillis = b.foregroundMillis + extra)
                }
            }
        }

        /** Sessions that aren't the continuation of a same-app piece ending exactly where they start. */
        fun genuineStarts(sessions: List<UsageSession>): List<UsageSession> {
            val ends = sessions.mapTo(HashSet()) { it.packageName to it.endMillis }
            return sessions.filter { (it.packageName to it.startMillis) !in ends }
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

        /**
         * What the change compares against (RANGE-12):
         * - 7 d / Week / Month / Year: the previous window's per-day average over its days since the first recorded
         *   day, so a shorter month or a baseline that started mid-way still compares fairly.
         * - Day / 24 h / 48 h: the previous window's total, only when that window lies entirely within tracking.
         * Nothing when the previous window has no usage or no countable day.
         */
        fun previousBasis(
            period: UsagePeriod,
            previousRange: TimeRange?,
            previousTotalMillis: Long?,
            firstRecordedDay: LocalDate?,
            zone: ZoneId,
        ): PreviousBasis {
            val total = previousTotalMillis?.takeIf { it > 0 }
            if (previousRange == null || total == null || firstRecordedDay == null) return PreviousBasis.NONE
            val days = daysSince(previousRange.firstDay, previousRange.lastDay, firstRecordedDay)
            val trackingStart = firstRecordedDay.atStartOfDay(zone).toInstant().toEpochMilli()
            return when {
                period.hasDailyAverage && days > 0 -> PreviousBasis(total, total / days)
                !period.hasDailyAverage && previousRange.fromMillis >= trackingStart -> PreviousBasis(total, null)
                else -> PreviousBasis.NONE
            }
        }

        /** Shortens [this] to the part of [current] that has elapsed, when [current] is still running. */
        private fun TimeRange.clipToElapsed(current: TimeRange, now: Long, zone: ZoneId): TimeRange {
            if (current.toMillis <= now) return this
            val elapsed = (now - current.fromMillis).coerceAtLeast(0)
            val to = minOf(fromMillis + elapsed, toMillis)
            return TimeRange(fromMillis, to, firstDay, maxOf(firstDay, localDate(maxOf(to - 1, fromMillis), zone)))
        }

        /**
         * Days the daily average divides by (decided 2026-11-30): EVERY elapsed calendar day of the period (today
         * included) since the first recorded day. Days without usage count as zero on purpose. 0 for Day / 24 h /
         * 48 h (no average shown) and when nothing has been recorded.
         */
        fun averageDays(period: UsagePeriod, range: TimeRange, firstRecordedDay: LocalDate?, today: LocalDate): Int {
            if (!period.hasDailyAverage || firstRecordedDay == null) return 0
            return daysSince(range.firstDay, minOf(range.lastDay, today), firstRecordedDay)
        }

        private val UsagePeriod.hasDailyAverage: Boolean
            get() = kind !in setOf(PeriodKind.DAY, PeriodKind.LAST_24H, PeriodKind.LAST_48H)

        /** Days in [from, to] that aren't before [firstRecordedDay]. */
        private fun daysSince(from: LocalDate, to: LocalDate, firstRecordedDay: LocalDate): Int {
            val start = maxOf(from, firstRecordedDay)
            return if (to.isBefore(start)) 0 else (ChronoUnit.DAYS.between(start, to) + 1).toInt()
        }

        private fun localDate(millis: Long, zone: ZoneId): LocalDate =
            Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

        private fun TimeBucket.toRange(zone: ZoneId): TimeRange =
            TimeRange(fromMillis, toMillis, start.toLocalDate(), localDate(maxOf(toMillis - 1, fromMillis), zone))

        private fun TimeBucket.containsInstant(millis: Long): Boolean = millis in fromMillis until toMillis
    }
}
