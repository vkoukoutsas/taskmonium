package com.vkoukoutsas.taskmonium.core.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.WeekFields

/** CMB-07: what a repeat count counts. */
enum class RepeatUnit {
    /** "On N days a week / month / year": the goal's amount is for each day. */
    DAY,

    /** "In N weeks a month / year": the goal's amount is for each week (C11). */
    WEEK,
}

/**
 * CMB-07 (C5): a goal met on [count] days or weeks of its period instead of once over it, e.g. "8,000 steps on 5 days
 * a week", "under 2 h on 5 of 7 days", "3 gym sessions in 3 weeks a month". Only days the goal is active count (C4).
 */
data class RuleRepeat(val unit: RepeatUnit, val count: Int) {
    /** Days for a week, month or year (DAY); weeks for a month or a year (WEEK); [count] at most what fits. */
    fun isValidFor(period: RulePeriod, activeDays: Set<DayOfWeek>): Boolean {
        val most = maxCount(unit, period, activeDays) ?: return false
        return count in 1..most
    }

    companion object {
        /**
         * The most days or weeks [period] can have, active days only; null when the unit doesn't fit the period.
         * The editor caps the count with it (C4).
         */
        fun maxCount(unit: RepeatUnit, period: RulePeriod, activeDays: Set<DayOfWeek>): Int? = when (unit) {
            RepeatUnit.DAY -> when (period) {
                RulePeriod.Weekly -> activeDays.size
                RulePeriod.Monthly -> minOf(RulePeriod.MAX_DAYS_IN_MONTH, activeDays.size * MAX_WEEKS_IN_MONTH)
                RulePeriod.Yearly -> minOf(RulePeriod.MAX_CUSTOM_DAYS, activeDays.size * MAX_WEEKS_IN_YEAR)
                else -> null
            }

            RepeatUnit.WEEK -> when (period) {
                RulePeriod.Monthly -> MAX_WEEKS_IN_MONTH
                RulePeriod.Yearly -> MAX_WEEKS_IN_YEAR
                else -> null
            }
        }?.takeIf { it > 0 }

        /** A month has at most 5 weeks ending in it (C10). */
        const val MAX_WEEKS_IN_MONTH = 5

        /** A year has 52 or 53 weeks ending in it (C10). */
        const val MAX_WEEKS_IN_YEAR = 53
    }
}

/**
 * CMB-07: a repeat-count goal in its current period: [done] of [count] days or weeks so far, [left] still to come
 * (the current one included while it isn't decided), [current] = this day's or week's own progress.
 */
data class RepeatProgress(
    val unit: RepeatUnit,
    val done: Int,
    val count: Int,
    val left: Int,
    val current: RuleProgress? = null,
) {
    val isMet: Boolean get() = done >= count

    /** "No longer possible this week": even every day or week left can't make [count]. */
    val isPossible: Boolean get() = done + left >= count
}

/**
 * CMB-07: the days or weeks of [window] a repeat count counts: active days (C4), or the weeks that end in it (C10:
 * a week crossing into the next month or year counts in the one it ends in), each as its own window.
 */
fun RuleRepeat.unitsOf(window: DateWindow, activeDays: Set<DayOfWeek>, weekFields: WeekFields): List<DateWindow> =
    when (unit) {
        RepeatUnit.DAY -> generateSequence(window.first) { it.plusDays(1) }
            .takeWhile { !it.isAfter(window.last) }
            .filter { it.dayOfWeek in activeDays }
            .map { DateWindow(it, it) }
            .toList()

        RepeatUnit.WEEK -> {
            val weekStart = window.first.with(weekFields.dayOfWeek(), 1)
            val firstWeekEnd = weekStart.plusDays(RulePeriod.DAYS_IN_WEEK - 1L)
            generateSequence(firstWeekEnd) { it.plusWeeks(1) }
                .takeWhile { !it.isAfter(window.last) }
                .map { end: LocalDate -> DateWindow(end.minusDays(RulePeriod.DAYS_IN_WEEK - 1L), end) }
                .toList()
        }
    }

/** CMB-07: one day or week of a repeat-count goal as a goal of its own: same id and uid, no repeat count. */
fun UsageRule.unitCopy(): UsageRule = copy(repeat = null, period = unitPeriod)

/** CMB-07: whether one day or week of a goal counts towards its repeat count: reached, or kept under. */
fun RuleRepeat.Companion.isSuccess(type: RuleType, status: ResultStatus): Boolean =
    if (type == RuleType.MIN_GOAL) status == ResultStatus.MET else status == ResultStatus.RESPECTED
