package com.vkoukoutsas.taskmonium.core.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields

/**
 * A goal or limit (GOAL epic) over a [period]. Examples:
 *   - LIMIT     Entertainment   at most 1 h a day        -> notifies at 80 % and 100 % (GOAL-06)
 *   - MAX_GOAL  Social          try to stay under 1 h    -> soft: shown as progress, no interruption
 *   - MIN_GOAL  German learning at least 2 h a day       -> "reached" at 100 %; reminders until then
 *   - MIN_GOAL  German learning at least 10 h a week     -> flexible: a low daily goal plus a higher weekly one
 * App, category and total rules are evaluated independently (GOAL-09): the same minutes count for every rule.
 */
data class UsageRule(
    val id: Long,
    val target: RuleTarget,
    val type: RuleType,
    /** The amount for the whole [period]: per day, per week, per month or for the custom dates. */
    val targetMinutes: Int,
    /** Days a daily rule applies to; e.g. weekdays only. Ignored by longer periods. */
    val activeDays: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val enabled: Boolean = true,
    /** Stable identity across edits, export and restore; assigned on first save. */
    val uid: String = "",
    /** The target's name when saved (app label, category name): shown when the target can't be resolved. */
    val targetLabel: String? = null,
    val period: RulePeriod = RulePeriod.Daily,
) {
    /** What keeps this rule from being saved as it is (GOAL-02 / GOAL-11); empty = valid. */
    fun problems(): Set<RuleProblem> = buildSet {
        if (targetMinutes !in MIN_MINUTES..maxMinutes()) add(RuleProblem.MINUTES_OUT_OF_RANGE)
        if (period == RulePeriod.Daily && activeDays.isEmpty()) add(RuleProblem.NO_ACTIVE_DAYS)
        if (enabled && target == RuleTarget.NoTarget) add(RuleProblem.NO_TARGET)
        if (period is RulePeriod.Custom && !period.isValid) add(RuleProblem.INVALID_DATES)
    }

    /** The longest possible amount: every minute of every day in the period. */
    fun maxMinutes(): Int = MAX_MINUTES * period.maxDays

    val limitMillis: Long get() = targetMinutes * 60_000L

    companion object {
        const val MIN_MINUTES = 1

        /** A whole day; longer periods allow this per day of the period. */
        const val MAX_MINUTES = 24 * 60
    }
}

enum class RuleProblem { MINUTES_OUT_OF_RANGE, NO_ACTIVE_DAYS, NO_TARGET, INVALID_DATES }

/** The stretch of time a rule's amount is for. */
sealed interface RulePeriod {
    /** Every day (the rule's active days). */
    data object Daily : RulePeriod

    /** Each calendar week, following the week setting (ISO Monday start by default). */
    data object Weekly : RulePeriod

    /** Each calendar month. */
    data object Monthly : RulePeriod

    /** Once, from [start] to [end] inclusive, e.g. a two-week course. */
    data class Custom(val start: LocalDate, val end: LocalDate) : RulePeriod {
        val isValid: Boolean
            get() = !end.isBefore(start) && ChronoUnit.DAYS.between(start, end) < MAX_CUSTOM_DAYS
    }

    /** Days in the longest instance of the period: limits the amount (7 × 24 h for a week). */
    val maxDays: Int
        get() = when (this) {
            Daily -> 1
            Weekly -> DAYS_IN_WEEK
            Monthly -> MAX_DAYS_IN_MONTH
            is Custom -> if (isValid) (ChronoUnit.DAYS.between(start, end) + 1).toInt() else 1
        }

    /** The instance of the period that contains [today]; null when custom dates haven't started or have ended. */
    fun windowFor(today: LocalDate, weekFields: WeekFields = WeekFields.ISO): DateWindow? = when (this) {
        Daily -> DateWindow(today, today)

        Weekly -> {
            val start = today.with(weekFields.dayOfWeek(), 1)
            DateWindow(start, start.plusDays(DAYS_IN_WEEK - 1L))
        }

        Monthly -> YearMonth.from(today).let { DateWindow(it.atDay(1), it.atEndOfMonth()) }

        is Custom -> DateWindow(start, end).takeIf { isValid && today in it }
    }

    companion object {
        const val DAYS_IN_WEEK = 7
        const val MAX_DAYS_IN_MONTH = 31

        /** Custom dates cover at most a year. */
        const val MAX_CUSTOM_DAYS = 366
    }
}

/** Calendar days [first]..[last], inclusive. */
data class DateWindow(val first: LocalDate, val last: LocalDate) {
    operator fun contains(day: LocalDate): Boolean = !day.isBefore(first) && !day.isAfter(last)

    val days: Int get() = (ChronoUnit.DAYS.between(first, last) + 1).toInt()

    /** Days left including [today]. */
    fun daysLeft(today: LocalDate): Int = (ChronoUnit.DAYS.between(today, last) + 1).toInt().coerceIn(0, days)
}

enum class RuleType {
    /** Hard cap: never exceed. Notifies at 80 % and 100 % (GOAL-06). */
    LIMIT,

    /** Soft cap: try to stay under. Progress only. */
    MAX_GOAL,

    /** Target: try to reach at least this much (e.g. a learning app or category). Reminders until reached. */
    MIN_GOAL,
    ;

    /** LIMIT and MAX_GOAL: less is better. */
    val isCap: Boolean get() = this != MIN_GOAL
}

sealed interface RuleTarget {
    data class App(val packageName: String) : RuleTarget
    data class CategoryTarget(val categoryId: Long) : RuleTarget
    data object TotalScreenTime : RuleTarget

    /** CAT-07: the rule's category was deleted. A disabled draft until the user picks a new target. */
    data object NoTarget : RuleTarget

    /** Whether [app]'s minutes count toward this target (DET-05): its own rules, its category's, the total. */
    fun appliesTo(app: TrackedApp): Boolean = when (this) {
        is App -> packageName == app.packageName
        is CategoryTarget -> app.categoryId == categoryId
        TotalScreenTime -> !app.isExcluded
        NoTarget -> false
    }
}

/**
 * A rule evaluated now: [usedMillis] since the start of its current [window] (today for a daily rule).
 * [window] is null when the rule isn't running (paused, other weekday, custom dates not current).
 */
data class RuleProgress(
    val rule: UsageRule,
    val usedMillis: Long,
    val status: RuleStatus,
    val window: DateWindow? = null,
    /** Days left in [window] including today; 1 for a daily rule. */
    val daysLeft: Int = 1,
) {
    val limitMillis: Long get() = rule.limitMillis
    val fraction: Float get() = if (limitMillis == 0L) 0f else usedMillis.toFloat() / limitMillis

    /** Time left before a cap is reached, or still needed for a minimum goal; 0 once past it. */
    val remainingMillis: Long get() = (limitMillis - usedMillis).coerceAtLeast(0)

    /** For a goal over several days: what's still needed per remaining day, today included. */
    val perDayToGo: Long get() = if (daysLeft <= 0) remainingMillis else remainingMillis / daysLeft
}

enum class RuleStatus {
    /** Disabled by the user, or a draft without a target (CAT-07). */
    PAUSED,

    /** Not running today: another weekday for a daily rule, or custom dates that haven't started or have ended. */
    NOT_ACTIVE_TODAY,
    ON_TRACK,
    WARNING,
    EXCEEDED,
    REACHED,
    ;

    /** Shown as a problem: a cap at 80 % or more. */
    val needsAttention: Boolean get() = this == WARNING || this == EXCEEDED
}
