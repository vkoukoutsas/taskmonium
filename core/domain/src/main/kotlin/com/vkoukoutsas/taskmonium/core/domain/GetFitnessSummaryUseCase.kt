package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.model.ActivityCluster
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.ActivitySession
import com.vkoukoutsas.taskmonium.core.model.ActivityTotals
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.TimeBucket
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/** One chart bar of the Fitness tab. [steps] null = no step data in the bucket (not 0). */
data class FitnessBucketTotal(
    val bucket: TimeBucket,
    val steps: Long?,
    val activeMillis: Map<ActivityGroup, Long>,
    val isCurrent: Boolean,
)

/** Everything the Fitness tab shows for one period (FIT-08). */
data class FitnessPeriodSummary(
    val period: UsagePeriod,
    val range: TimeRange,
    val buckets: List<FitnessBucketTotal>,
    /** Null = no step data in the period. */
    val steps: Long?,
    /** Steps per elapsed day with data coverage (zero days count); null for a day or a rolling window. */
    val stepsDailyAverage: Long?,
    val averageDays: Int,
    /** The previous period's steps per day, for "▲ 12 %"; null = nothing to compare. */
    val previousStepsDailyAverage: Long?,
    val groups: Map<ActivityGroup, ActivityTotals>,
    /** Activities in the period, newest first; overlapping recordings grouped. */
    val activities: List<ActivityCluster>,
    val firstDataDay: LocalDate?,
) {
    /** −0.12 = "−12 %" per day vs the previous period. */
    val stepsChange: Double?
        get() {
            val previous = previousStepsDailyAverage?.takeIf { it > 0 } ?: return null
            val current = stepsDailyAverage ?: return null
            return (current - previous).toDouble() / previous
        }
}

/**
 * FIT-08: fitness for a [UsagePeriod] in the clock's zone: steps per chart bucket from the stored hours, activity time
 * per group (overlapping recordings once), the activity list, a daily average over the elapsed days since the first
 * data (same rule as RANGE-12) and the previous period's average for comparison.
 */
class GetFitnessSummaryUseCase @Inject constructor(private val fitnessRepository: FitnessRepository) {
    operator fun invoke(period: UsagePeriod, clock: ClockSnapshot): Flow<FitnessPeriodSummary> {
        val range = period.range(clock.nowMillis, clock.zone)
        val previousRange = previousRange(period, clock)
        return combine(
            fitnessRepository.observeHours(FitnessMetric.STEPS, range),
            fitnessRepository.observeSessions(range),
            previousRange?.let { fitnessRepository.observeHours(FitnessMetric.STEPS, it) } ?: flowOf(null),
            fitnessRepository.observeFirstDataMillis(),
        ) { hours, sessions, previousHours, firstMillis ->
            val firstDay = firstMillis?.let { Instant.ofEpochMilli(it).atZone(clock.zone).toLocalDate() }
            summarize(period, range, clock, hours, sessions, previousHours, previousRange, firstDay)
        }
    }

    companion object {
        /** The 7 days before the last 7 days: 13 to 7 days ago. */
        private const val PREVIOUS_7D_FIRST = 13L
        private const val PREVIOUS_7D_LAST = 7L

        @Suppress("LongParameterList") // the inputs of one summary, kept pure for tests
        fun summarize(
            period: UsagePeriod,
            range: TimeRange,
            clock: ClockSnapshot,
            hours: List<FitnessHour>,
            sessions: List<ActivitySession>,
            previousHours: List<FitnessHour>?,
            previousRange: TimeRange?,
            firstDataDay: LocalDate?,
        ): FitnessPeriodSummary {
            val clusters = ActivityCluster.of(sessions)
            val buckets = period.buckets(clock.nowMillis, clock.zone).map { bucket ->
                val inBucket = hours.filter { it.startMillis >= bucket.fromMillis && it.startMillis < bucket.toMillis }
                FitnessBucketTotal(
                    bucket = bucket,
                    steps = inBucket.takeIf { it.isNotEmpty() }?.sumOf { it.value }?.toLong(),
                    activeMillis = ActivityGroup.entries.associateWith { group ->
                        clustersOf(sessions, group).sumOf { it.activeMillisIn(bucket.fromMillis, bucket.toMillis) }
                    },
                    isCurrent = clock.nowMillis >= bucket.fromMillis && clock.nowMillis < bucket.toMillis,
                )
            }
            val steps = hours.takeIf { it.isNotEmpty() }?.sumOf { it.value }?.toLong()
            val days = averageDays(period, range, clock.today, firstDataDay)
            return FitnessPeriodSummary(
                period = period,
                range = range,
                buckets = buckets,
                steps = steps,
                stepsDailyAverage = if (days > 0) (steps ?: 0) / days else null,
                averageDays = days,
                previousStepsDailyAverage = previousAverage(previousHours, previousRange, firstDataDay),
                groups = ActivityGroup.entries.associateWith { group ->
                    val groupClusters = clustersOf(sessions, group)
                    ActivityTotals(
                        activeMillis = groupClusters.sumOf { it.activeMillisIn(range.fromMillis, range.toMillis) },
                        sessions = groupClusters.count { it.startMillis in range },
                    )
                },
                activities = clusters.sortedByDescending { it.startMillis },
                firstDataDay = firstDataDay,
            )
        }

        private fun clustersOf(sessions: List<ActivitySession>, group: ActivityGroup) =
            ActivityCluster.of(sessions.filter { it.type in group.types })

        /** Elapsed days of a multi-day period that are not before the first data; 0 for a day or rolling hours. */
        private fun averageDays(
            period: UsagePeriod,
            range: TimeRange,
            today: LocalDate,
            firstDataDay: LocalDate?,
        ): Int {
            if (period.kind == PeriodKind.DAY || period is UsagePeriod.Rolling || firstDataDay == null) return 0
            val first = maxOf(range.firstDay, firstDataDay)
            val last = minOf(range.lastDay, today)
            return if (last.isBefore(first)) 0 else (ChronoUnit.DAYS.between(first, last) + 1).toInt()
        }

        private fun previousAverage(hours: List<FitnessHour>?, range: TimeRange?, firstDataDay: LocalDate?): Long? {
            val first = if (range != null && firstDataDay != null) maxOf(range.firstDay, firstDataDay) else null
            val days = if (range != null && first != null) ChronoUnit.DAYS.between(first, range.lastDay) + 1 else 0
            return if (hours.isNullOrEmpty() || days <= 0) null else hours.sumOf { it.value }.toLong() / days
        }

        /** The equivalent previous window for comparison: previous week, month, year, or the 7 days before. */
        private fun previousRange(period: UsagePeriod, clock: ClockSnapshot): TimeRange? = when {
            period is UsagePeriod.Last7Days -> {
                val today = clock.today
                range(today.minusDays(PREVIOUS_7D_FIRST), today.minusDays(PREVIOUS_7D_LAST), clock.zone)
            }

            period is UsagePeriod.CalendarPeriod && period.kind != PeriodKind.DAY -> {
                val previous = period.previous()
                range(previous.firstDay, previous.lastDay, clock.zone)
            }

            else -> null
        }

        private fun range(first: LocalDate, last: LocalDate, zone: ZoneId) = TimeRange(
            first.atStartOfDay(zone).toInstant().toEpochMilli(),
            last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
            first,
            last,
        )
    }
}
