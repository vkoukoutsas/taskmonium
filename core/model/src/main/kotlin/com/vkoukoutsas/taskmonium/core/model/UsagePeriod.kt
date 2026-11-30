package com.vkoukoutsas.taskmonium.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

/** The windows of the range selector, in selector order: `24h · 48h · 7d · Day · Week · Month · Year`. */
enum class PeriodKind(val bucketSize: BucketSize) {
    LAST_24H(BucketSize.HOUR),
    LAST_48H(BucketSize.HOUR),
    LAST_7_DAYS(BucketSize.DAY),
    DAY(BucketSize.HOUR),
    WEEK(BucketSize.DAY),
    MONTH(BucketSize.DAY),
    YEAR(BucketSize.MONTH),
    ;

    /** Calendar periods have ◀ ▶ navigation; rolling ones always end now / today. */
    val isCalendar: Boolean get() = this >= DAY
}

/** Size of one chart bar. */
enum class BucketSize { HOUR, DAY, MONTH }

/** How weeks are cut and numbered (RANGE-09). */
enum class WeekStart {
    /** ISO 8601: Monday start, week 1 = the week with the year's first Thursday. Default. */
    ISO,

    /** The locale's rules, e.g. Sunday start and US numbering in the US. */
    LOCALE,
    ;

    fun weekFields(locale: Locale): WeekFields = when (this) {
        ISO -> WeekFields.ISO
        LOCALE -> WeekFields.of(locale)
    }
}

/**
 * Half-open instant range `[fromMillis, toMillis)` plus the local calendar days it touches (inclusive), resolved in
 * the zone that was current at the time. Queries use the days to bound their scan on the `day_epoch` index.
 */
data class TimeRange(val fromMillis: Long, val toMillis: Long, val firstDay: LocalDate, val lastDay: LocalDate) {
    init {
        require(toMillis >= fromMillis) { "Empty range must not be inverted: $fromMillis > $toMillis" }
        require(!lastDay.isBefore(firstDay)) { "lastDay $lastDay before firstDay $firstDay" }
    }

    val durationMillis: Long get() = toMillis - fromMillis

    operator fun contains(millis: Long): Boolean = millis in fromMillis until toMillis

    /** Part of `[start, end)` that falls inside this range (0 when disjoint). */
    fun overlapMillis(start: Long, end: Long): Long = (minOf(end, toMillis) - maxOf(start, fromMillis)).coerceAtLeast(0)
}

/** One chart bar: `[fromMillis, toMillis)`, and [start] as local date-time for its label. */
data class TimeBucket(val fromMillis: Long, val toMillis: Long, val start: LocalDateTime)

/**
 * A window of time the user looks at (RANGE-01). Instances are zone-independent; [range] and [buckets] resolve them
 * against "now" and the CURRENT zone (from `TimeSource`), so DST days have 23 / 25 hours and rolling windows count
 * real hours.
 */
sealed interface UsagePeriod {
    val kind: PeriodKind
    val bucketSize: BucketSize get() = kind.bucketSize

    fun range(nowMillis: Long, zone: ZoneId): TimeRange

    /** The previous / next period of the same kind; null for rolling windows (they always end now). */
    fun previous(): UsagePeriod? = null
    fun next(): UsagePeriod? = null

    /** True when [today] lies inside the period (rolling windows are always current). */
    fun isCurrent(today: LocalDate): Boolean = true

    /** A day inside the period: persisted for the selection and kept when the user switches kind. */
    fun anchor(today: LocalDate): LocalDate = today

    /** Chart buckets covering [range] exactly: their durations add up to the range. */
    fun buckets(nowMillis: Long, zone: ZoneId): List<TimeBucket> {
        val range = range(nowMillis, zone)
        return when (bucketSize) {
            BucketSize.HOUR -> generateSequence(range.fromMillis) { it + HOUR_MS }
                .takeWhile { it < range.toMillis }
                .map { from ->
                    TimeBucket(from, minOf(from + HOUR_MS, range.toMillis), localDateTime(from, zone))
                }
                .toList()

            BucketSize.DAY -> generateSequence(range.firstDay) { it.plusDays(1) }
                .takeWhile { !it.isAfter(range.lastDay) }
                .map { day -> TimeBucket(day.startMillis(zone), day.plusDays(1).startMillis(zone), day.atStartOfDay()) }
                .toList()

            BucketSize.MONTH -> generateSequence(YearMonth.from(range.firstDay)) { it.plusMonths(1) }
                .takeWhile { !it.isAfter(YearMonth.from(range.lastDay)) }
                .map { month ->
                    val first = month.atDay(1)
                    TimeBucket(first.startMillis(zone), first.plusMonths(1).startMillis(zone), first.atStartOfDay())
                }
                .toList()
        }
    }

    /** Last 24 h / 48 h, ending now. */
    data class Rolling(val hours: Int) : UsagePeriod {
        init {
            require(hours == HOURS_24 || hours == HOURS_48) { "Only 24 h and 48 h windows exist, got $hours" }
        }

        override val kind: PeriodKind get() = if (hours == HOURS_24) PeriodKind.LAST_24H else PeriodKind.LAST_48H

        override fun range(nowMillis: Long, zone: ZoneId): TimeRange {
            val from = nowMillis - hours * HOUR_MS
            return TimeRange(from, nowMillis, localDate(from, zone), localDate(nowMillis, zone))
        }

        companion object {
            private const val HOURS_24 = 24
            private const val HOURS_48 = 48
            val Last24Hours = Rolling(HOURS_24)
            val Last48Hours = Rolling(HOURS_48)
        }
    }

    /** Today + the 6 previous calendar days (today counts so far). Not a rolling 168 h window. */
    data object Last7Days : UsagePeriod {
        override val kind: PeriodKind get() = PeriodKind.LAST_7_DAYS

        override fun range(nowMillis: Long, zone: ZoneId): TimeRange {
            val today = localDate(nowMillis, zone)
            val first = today.minusDays(6)
            return TimeRange(first.startMillis(zone), today.plusDays(1).startMillis(zone), first, today)
        }
    }

    /** Periods made of whole local days, with previous / next navigation. */
    sealed interface CalendarPeriod : UsagePeriod {
        val firstDay: LocalDate
        val lastDay: LocalDate

        override fun range(nowMillis: Long, zone: ZoneId): TimeRange =
            TimeRange(firstDay.startMillis(zone), lastDay.plusDays(1).startMillis(zone), firstDay, lastDay)

        override fun isCurrent(today: LocalDate): Boolean = !today.isBefore(firstDay) && !today.isAfter(lastDay)

        override fun anchor(today: LocalDate): LocalDate = if (isCurrent(today)) today else firstDay

        override fun previous(): CalendarPeriod
        override fun next(): CalendarPeriod
    }

    data class Day(val date: LocalDate) : CalendarPeriod {
        override val kind: PeriodKind get() = PeriodKind.DAY
        override val firstDay: LocalDate get() = date
        override val lastDay: LocalDate get() = date
        override fun previous() = Day(date.minusDays(1))
        override fun next() = Day(date.plusDays(1))
    }

    /** Seven days starting on [start], which must be the first day of a week under [weekFields]. */
    data class Week(val start: LocalDate, val weekFields: WeekFields = WeekFields.ISO) : CalendarPeriod {
        init {
            require(start.get(weekFields.dayOfWeek()) == 1) { "$start is not the first day of a week ($weekFields)" }
        }

        override val kind: PeriodKind get() = PeriodKind.WEEK
        override val firstDay: LocalDate get() = start
        override val lastDay: LocalDate get() = start.plusDays(6)

        /** 1..53 under [weekFields]; with ISO, week 1 may start in the previous December. */
        val weekNumber: Int get() = start.get(weekFields.weekOfWeekBasedYear())

        /** The year the week is numbered in, which can differ from [start]'s calendar year. */
        val weekBasedYear: Int get() = start.get(weekFields.weekBasedYear())

        override fun previous() = Week(start.minusWeeks(1), weekFields)
        override fun next() = Week(start.plusWeeks(1), weekFields)

        companion object {
            fun containing(date: LocalDate, weekFields: WeekFields = WeekFields.ISO) =
                Week(date.with(weekFields.dayOfWeek(), 1), weekFields)
        }
    }

    data class Month(val month: YearMonth) : CalendarPeriod {
        override val kind: PeriodKind get() = PeriodKind.MONTH
        override val firstDay: LocalDate get() = month.atDay(1)
        override val lastDay: LocalDate get() = month.atEndOfMonth()
        override fun previous() = Month(month.minusMonths(1))
        override fun next() = Month(month.plusMonths(1))
    }

    data class Year(val year: Int) : CalendarPeriod {
        override val kind: PeriodKind get() = PeriodKind.YEAR
        override val firstDay: LocalDate get() = LocalDate.of(year, 1, 1)
        override val lastDay: LocalDate get() = LocalDate.of(year, 12, 31)
        override fun previous() = Year(year - 1)
        override fun next() = Year(year + 1)
    }

    companion object {
        /** The period of [kind] that contains [anchor] (rolling kinds ignore the anchor). */
        fun of(kind: PeriodKind, anchor: LocalDate, weekFields: WeekFields = WeekFields.ISO): UsagePeriod =
            when (kind) {
                PeriodKind.LAST_24H -> Rolling.Last24Hours
                PeriodKind.LAST_48H -> Rolling.Last48Hours
                PeriodKind.LAST_7_DAYS -> Last7Days
                PeriodKind.DAY -> Day(anchor)
                PeriodKind.WEEK -> Week.containing(anchor, weekFields)
                PeriodKind.MONTH -> Month(YearMonth.from(anchor))
                PeriodKind.YEAR -> Year(anchor.year)
            }
    }
}

private const val HOUR_MS = 3_600_000L

private fun LocalDate.startMillis(zone: ZoneId): Long = atStartOfDay(zone).toInstant().toEpochMilli()

private fun localDate(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

private fun localDateTime(millis: Long, zone: ZoneId): LocalDateTime =
    Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
