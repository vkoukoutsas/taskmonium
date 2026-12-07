package com.vkoukoutsas.taskmonium.core.model

import java.time.LocalDate

/** Usage in one chart bucket. [isCurrent] = the bucket containing "now" (highlighted). */
data class BucketTotal(
    val bucket: TimeBucket,
    val foregroundMillis: Long,
    val sessionCount: Int,
    val isCurrent: Boolean,
)

/** Headline numbers of a period (RANGE-06). */
data class PeriodStats(
    val totalMillis: Long,
    val opens: Int,
    val longestSessionMillis: Long,
    /**
     * [totalMillis] ÷ [averageDays]: days of the period that have elapsed (today included) and are not before the
     * first recorded day. Null for single-day and rolling-hour periods, and when no such day exists.
     */
    val dailyAverageMillis: Long?,
    val averageDays: Int,
    /** Total of the previous equivalent period (same elapsed length when this one is partial); null = no comparison. */
    val previousTotalMillis: Long?,
    /** The period hasn't ended yet: label it "so far". */
    val isPartial: Boolean,
    /**
     * Per-day average of the previous window (7 d / Week / Month / Year, RANGE-12). When set, the change compares
     * per-day averages instead of totals, so unequal lengths and partly tracked baselines compare fairly.
     */
    val previousDailyAverageMillis: Long? = null,
) {
    /** The change compares per-day averages ("−12 % per day"), not totals. */
    val isPerDayChange: Boolean get() = previousDailyAverageMillis != null

    /** −0.12 = "−12 %" vs the previous period; null when there is nothing to compare with. */
    val changeFraction: Double?
        get() {
            val previousAverage = previousDailyAverageMillis
            val currentAverage = dailyAverageMillis
            return when {
                previousAverage == null -> previousTotalMillis?.takeIf { it > 0 }?.let { change(totalMillis, it) }
                previousAverage > 0 && currentAverage != null -> change(currentAverage, previousAverage)
                else -> null
            }
        }

    private fun change(current: Long, previous: Long): Double = (current - previous).toDouble() / previous
}

/** Everything a usage screen needs for one period: apps (most used first), chart buckets and stats. */
data class PeriodUsage(
    val period: UsagePeriod,
    val range: TimeRange,
    val apps: List<AppUsage>,
    val buckets: List<BucketTotal>,
    val stats: PeriodStats,
    /** First day with any data (null = nothing recorded yet), for empty states and navigation bounds. */
    val firstRecordedDay: LocalDate?,
    /**
     * DNT-08 / DNT-10: kept daily totals of not-tracked apps. Already part of [stats] and [buckets] for calendar
     * periods; shown apart (approximate) for rolling 24 h / 48 h. Empty for one app.
     */
    val other: OtherUsage = OtherUsage.NONE,
    /** TRK-06: unlocks in the range (all apps only; null for one app). */
    val unlocks: Int? = null,
)
