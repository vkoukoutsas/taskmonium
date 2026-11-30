package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import java.time.LocalDate
import java.time.temporal.WeekFields

/**
 * What the user picked in a range selector: a [kind] and a day inside the period. [anchor] = null means "the current
 * period", which follows the clock (Day stays "Today" after midnight). Small enough for SavedStateHandle and nav args.
 */
data class PeriodSelection(val kind: PeriodKind, val anchor: LocalDate? = null) {

    /** The concrete period; anchors in the future are pulled back to today. */
    fun resolve(today: LocalDate, weekFields: WeekFields): UsagePeriod =
        UsagePeriod.of(kind, anchor?.let { minOf(it, today) } ?: today, weekFields)

    /** "WEEK" (current) or "WEEK@20415" (anchor epoch day): one SavedStateHandle value / nav argument. */
    fun encode(): String = anchor?.let { "${kind.name}@${it.toEpochDay()}" } ?: kind.name

    companion object {
        /** Inverse of [encode]; null for null or unreadable input (e.g. a kind renamed in a later version). */
        fun decode(value: String?): PeriodSelection? {
            val kind = value?.let { v -> PeriodKind.entries.firstOrNull { it.name == v.substringBefore('@') } }
            val anchor = value?.substringAfter('@', "")?.toLongOrNull()?.let(LocalDate::ofEpochDay)
            return kind?.let { PeriodSelection(it, anchor) }
        }

        fun of(period: UsagePeriod, today: LocalDate) =
            PeriodSelection(period.kind, if (period.isCurrent(today)) null else period.anchor(today))

        /**
         * Switch to [kind] but keep the place: Day 17 Sep → Week → the week containing 17 Sep; Month Sep → Day →
         * 1 Sep; a current period stays current. [shown] = null (nothing shown yet) → the current period.
         */
        fun switchKind(kind: PeriodKind, shown: UsagePeriod?, today: LocalDate) =
            PeriodSelection(kind, shown?.takeUnless { it.isCurrent(today) }?.anchor(today))
    }
}

/** Navigation bounds (RANGE-05): never into the future, never before the first recorded day. */
object PeriodNavigation {
    fun canGoBack(period: UsagePeriod, firstRecordedDay: LocalDate?): Boolean =
        period is UsagePeriod.CalendarPeriod && firstRecordedDay != null && period.firstDay.isAfter(firstRecordedDay)

    fun canGoForward(period: UsagePeriod, today: LocalDate): Boolean =
        period is UsagePeriod.CalendarPeriod && period.lastDay.isBefore(today)

    /** A period from the picker can be shown when it overlaps [first recorded day, today]. */
    fun isSelectable(period: UsagePeriod, today: LocalDate, firstRecordedDay: LocalDate?): Boolean = when (period) {
        is UsagePeriod.CalendarPeriod ->
            !period.firstDay.isAfter(today) && (firstRecordedDay == null || !period.lastDay.isBefore(firstRecordedDay))

        else -> true
    }
}
