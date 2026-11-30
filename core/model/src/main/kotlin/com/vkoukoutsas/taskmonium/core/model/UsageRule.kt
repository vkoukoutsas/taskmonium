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
 *   - MIN_GOAL  Steps           at least 8,000 a day     -> a fitness goal (FIT-12), read from Health Connect
 * App, category and total rules are evaluated independently (GOAL-09): the same minutes count for every rule.
 */
data class UsageRule(
    val id: Long,
    val target: RuleTarget,
    val type: RuleType,
    /**
     * The amount for the whole [period] (per day, per week, per month or for the custom dates), in the unit of the
     * target's [RuleMetric]: minutes for screen time and activity time, steps, or a number of sessions.
     */
    val amount: Int,
    /** Days a daily rule applies to; e.g. weekdays only. Ignored by longer periods. */
    val activeDays: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val enabled: Boolean = true,
    /** Stable identity across edits, export and restore; assigned on first save. */
    val uid: String = "",
    /** The target's name when saved (app label, category name): shown when the target can't be resolved. */
    val targetLabel: String? = null,
    val period: RulePeriod = RulePeriod.Daily,
) {
    val metric: RuleMetric get() = target.metric
    val domain: TrackingDomain get() = metric.domain

    /** What keeps this rule from being saved as it is (GOAL-02 / GOAL-11 / FIT-12); empty = valid. */
    fun problems(): Set<RuleProblem> = buildSet {
        if (amount !in minAmount()..maxAmount()) add(RuleProblem.AMOUNT_OUT_OF_RANGE)
        if (period == RulePeriod.Daily && activeDays.isEmpty()) add(RuleProblem.NO_ACTIVE_DAYS)
        if (enabled && target == RuleTarget.NoTarget) add(RuleProblem.NO_TARGET)
        if (period is RulePeriod.Custom && !period.isValid) add(RuleProblem.INVALID_DATES)
        if (domain == TrackingDomain.FITNESS && type != RuleType.MIN_GOAL) add(RuleProblem.UNSUPPORTED_TYPE)
    }

    fun minAmount(): Int = metric.minPerDay

    /** The largest amount: the metric's daily maximum for every day in the period (24 h a day for time). */
    fun maxAmount(): Int = metric.maxPerDay * period.maxDays

    /** [amount] in the metric's base unit: milliseconds for time, otherwise the amount itself. */
    val targetAmount: Long get() = amount * metric.baseUnitsPerAmount

    companion object {
        const val MIN_MINUTES = 1

        /** A whole day; longer periods allow this per day of the period. */
        const val MAX_MINUTES = 24 * 60
    }
}

enum class RuleProblem { AMOUNT_OUT_OF_RANGE, NO_ACTIVE_DAYS, NO_TARGET, INVALID_DATES, UNSUPPORTED_TYPE }

/**
 * What a rule measures (FIT-12). Stored by name, so new metrics need no migration. [baseUnitsPerAmount] converts the
 * rule's amount into the unit progress is measured in: time is measured in milliseconds, counts as themselves.
 */
enum class RuleMetric(
    val domain: TrackingDomain,
    val baseUnitsPerAmount: Long,
    val minPerDay: Int,
    val maxPerDay: Int,
) {
    /** Minutes of foreground app use. */
    SCREEN_TIME(TrackingDomain.SCREEN_TIME, MINUTE_MS, UsageRule.MIN_MINUTES, UsageRule.MAX_MINUTES),

    /** Steps from Health Connect. */
    STEPS(TrackingDomain.FITNESS, 1, MIN_STEPS, MAX_STEPS_PER_DAY),

    /** Minutes of walks, hikes or rides (overlapping recordings count once). */
    ACTIVITY_MINUTES(TrackingDomain.FITNESS, MINUTE_MS, UsageRule.MIN_MINUTES, UsageRule.MAX_MINUTES),

    /** Number of walks, hikes or rides. */
    ACTIVITY_SESSIONS(TrackingDomain.FITNESS, 1, 1, MAX_SESSIONS_PER_DAY),
    ;

    /** Progress is a duration in milliseconds (screen time, activity minutes). */
    val isTime: Boolean get() = baseUnitsPerAmount == MINUTE_MS
}

private const val MINUTE_MS = 60_000L
private const val MIN_STEPS = 100
private const val MAX_STEPS_PER_DAY = 100_000
private const val MAX_SESSIONS_PER_DAY = 10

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
    /** What the target is measured in; screen-time targets measure minutes of use. */
    val metric: RuleMetric get() = RuleMetric.SCREEN_TIME

    data class App(val packageName: String) : RuleTarget
    data class CategoryTarget(val categoryId: Long) : RuleTarget
    data object TotalScreenTime : RuleTarget

    /** CAT-07: the rule's category was deleted. A disabled draft until the user picks a new target. */
    data object NoTarget : RuleTarget

    /**
     * FIT-12: steps, or minutes / sessions of an [ActivityGroup] (null = any tracked activity). [group] is ignored for
     * [RuleMetric.STEPS].
     */
    data class Fitness(override val metric: RuleMetric, val group: ActivityGroup? = null) : RuleTarget {
        init {
            require(metric.domain == TrackingDomain.FITNESS) { "$metric is not a fitness metric" }
        }
    }

    /** Whether [app]'s minutes count toward this target (DET-05): its own rules, its category's, the total. */
    fun appliesTo(app: TrackedApp): Boolean = when (this) {
        is App -> packageName == app.packageName
        is CategoryTarget -> app.categoryId == categoryId
        TotalScreenTime -> !app.isExcluded
        NoTarget, is Fitness -> false
    }
}

/**
 * A rule evaluated now: [used] since the start of its current [window] (today for a daily rule), in the metric's base
 * unit (milliseconds for time, otherwise a count). [window] is null when the rule isn't running (paused, other
 * weekday, custom dates not current). [hasData] = false: nothing was recorded for the window yet (fitness: Health
 * Connect has no record), which is not the same as zero.
 */
data class RuleProgress(
    val rule: UsageRule,
    val used: Long,
    val status: RuleStatus,
    val window: DateWindow? = null,
    /** Days left in [window] including today; 1 for a daily rule. */
    val daysLeft: Int = 1,
    val hasData: Boolean = true,
) {
    val targetAmount: Long get() = rule.targetAmount
    val fraction: Float get() = if (targetAmount == 0L) 0f else used.toFloat() / targetAmount

    /** What's left before a cap is reached, or still needed for a minimum goal; 0 once past it. */
    val remaining: Long get() = (targetAmount - used).coerceAtLeast(0)

    /** For a goal over several days: what's still needed per remaining day, today included. */
    val perDayToGo: Long get() = if (daysLeft <= 0) remaining else remaining / daysLeft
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
