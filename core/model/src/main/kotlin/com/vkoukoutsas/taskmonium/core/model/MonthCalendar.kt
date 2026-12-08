package com.vkoukoutsas.taskmonium.core.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** CUS-11 (A-STR-4): how a day of a daily goal ended. */
enum class DayMark { REACHED, MISSED, NOT_COUNTED }

/** CUS-11 / RANGE-10: a goal's month calendar, from its stored one-day PERIOD results or its DAY results. */
object MonthCalendar {
    /** Each day with a one-day PERIOD result; longer windows (weekly, monthly goals) are left out. */
    fun marks(results: List<RuleResult>): Map<LocalDate, DayMark> =
        markOf(results.filter { it.unit == ResultUnit.PERIOD && it.window.first == it.window.last })

    /**
     * RANGE-10: the days of a repeat goal ("30 min on 3 days a week"), from its stored DAY results, so a weekly or
     * monthly repeat goal gets the same month calendar as a daily one.
     */
    fun dayUnitMarks(results: List<RuleResult>): Map<LocalDate, DayMark> =
        markOf(results.filter { it.unit == ResultUnit.DAY })

    private fun markOf(results: List<RuleResult>): Map<LocalDate, DayMark> = results
        .associate { result ->
            result.window.first to when {
                result.isSuccess -> DayMark.REACHED
                Streaks.isNeutral(result.status) -> DayMark.NOT_COUNTED
                else -> DayMark.MISSED
            }
        }

    /** [month] as weeks starting on [firstDay]; null pads the days of other months. */
    fun weeks(month: YearMonth, firstDay: DayOfWeek): List<List<LocalDate?>> {
        val lead = (month.atDay(1).dayOfWeek.value - firstDay.value + DAYS_IN_WEEK) % DAYS_IN_WEEK
        val days: List<LocalDate?> = List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
        return days.chunked(DAYS_IN_WEEK).map { week -> week + List(DAYS_IN_WEEK - week.size) { null } }
    }

    /** "12 of 20 days reached" for the days of [month] that counted. */
    fun summary(month: YearMonth, marks: Map<LocalDate, DayMark>): String {
        val own = marks.filterKeys { YearMonth.from(it) == month }.values
        val counted = own.count { it != DayMark.NOT_COUNTED }
        val reached = own.count { it == DayMark.REACHED }
        val texts = TextsHolder.current
        return if (counted == 0) texts.monthNothing() else texts.monthReached(reached, counted)
    }

    private const val DAYS_IN_WEEK = 7
}
