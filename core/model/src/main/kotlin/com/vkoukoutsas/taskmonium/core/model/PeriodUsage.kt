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
    /** Total of the previous equivalent period (same elapsed length when this one is partial); null = no data there. */
    val previousTotalMillis: Long?,
    /** The period hasn't ended yet: label it "so far". */
    val isPartial: Boolean,
) {
    /** −0.12 = "−12 %" vs the previous period; null when there is nothing to compare with. */
    val changeFraction: Double?
        get() = previousTotalMillis?.takeIf { it > 0 }?.let { (totalMillis - it).toDouble() / it }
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
)
