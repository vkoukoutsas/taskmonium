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
 *   - MIN_GOAL  Vitamin D       done every day           -> a custom goal (CUS-01), logged by hand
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
    /**
     * CUS-08, custom goals only: minute of the day for the reminder, [REMINDER_ANY_TIME] for a random time in the
     * shared window, null for no reminder. Other goals always use the shared window and ignore it.
     */
    val reminderMinute: Int? = null,
    /** CUS-10: when the user archived it (epoch millis); archived rules leave tiles, summary and reminders. */
    val archivedAt: Long? = null,
    /**
     * CMB-01: made inside a combined goal; it has no tile, reminder or achievement of its own and is deleted with the
     * combined goal.
     */
    val partOnly: Boolean = false,
    /** GOAL-10: when it was first saved (epoch millis); null for goals made before schema 11. */
    val createdAt: Long? = null,
    /**
     * CMB-07 (C5): met on [RuleRepeat.count] days or weeks of each [period] (a week, month or year) instead of once
     * over it; [amount] is then for each day or week. Null = the amount is for the whole period.
     */
    val repeat: RuleRepeat? = null,
) {
    val metric: RuleMetric get() = target.metric
    val domain: TrackingDomain get() = metric.domain
    val isArchived: Boolean get() = archivedAt != null

    /**
     * D-6 / ARCH-05: whether this rule can post a phone notification (limit warnings, goal reminders, "goal reached").
     * The 15-minute background check only runs while at least one rule can. "At most" goals without alerts are
     * silent, and personal goals notify only with a reminder.
     */
    val canNotify: Boolean
        get() = enabled && !isArchived && !partOnly && when (domain) {
            TrackingDomain.CUSTOM -> type == RuleType.MIN_GOAL && reminderMinute != null
            TrackingDomain.COMBINED -> type == RuleType.MIN_GOAL
            else -> type != RuleType.MAX_GOAL
        }

    /** What keeps this rule from being saved as it is (GOAL-02 / GOAL-11 / FIT-12 / CUS-01); empty = valid. */
    @Suppress("CyclomaticComplexMethod") // one flat check per rule of the editor
    fun problems(): Set<RuleProblem> = buildSet {
        if (amount !in minAmount()..maxAmount()) add(RuleProblem.AMOUNT_OUT_OF_RANGE)
        if (period == RulePeriod.Daily && activeDays.isEmpty()) add(RuleProblem.NO_ACTIVE_DAYS)
        if (enabled && target == RuleTarget.NoTarget) add(RuleProblem.NO_TARGET)
        if (period is RulePeriod.Custom && !period.isValid) add(RuleProblem.INVALID_DATES)
        if (period is RulePeriod.Once && !period.isValid) add(RuleProblem.INVALID_DATES)
        if (domain == TrackingDomain.FITNESS && type != RuleType.MIN_GOAL) add(RuleProblem.UNSUPPORTED_TYPE)
        if (domain == TrackingDomain.CUSTOM && type == RuleType.LIMIT) add(RuleProblem.UNSUPPORTED_TYPE)
        if (domain == TrackingDomain.COMBINED && type != RuleType.MIN_GOAL) add(RuleProblem.UNSUPPORTED_TYPE)
        if (period is RulePeriod.Once && domain !in ONE_OFF_DOMAINS) add(RuleProblem.UNSUPPORTED_TYPE)
        // CMB-02: a dated combined goal is for its days only, so it needs the last one.
        if (period is RulePeriod.Once && domain == TrackingDomain.COMBINED && period.due == null) {
            add(RuleProblem.INVALID_DATES)
        }
        (target as? RuleTarget.Combined)?.let { if (!it.isValid(enabled)) add(RuleProblem.INVALID_PARTS) }
        repeat?.let { if (!it.isValidFor(period, activeDays)) add(RuleProblem.INVALID_REPEAT) }
        if (reminderMinute != null && reminderMinute !in REMINDER_ANY_TIME until MAX_MINUTES) {
            add(RuleProblem.INVALID_REMINDER)
        }
        (target as? RuleTarget.Custom)?.let { custom ->
            val name = targetLabel?.trim().orEmpty()
            if (name.isEmpty() || name.length > MAX_NAME_LENGTH) add(RuleProblem.NO_NAME)
            if (!custom.isValid) add(RuleProblem.INVALID_UNIT)
        }
    }

    /** CUS-01: a one-off goal whose due day has passed. */
    fun isOverdue(today: LocalDate): Boolean = (period as? RulePeriod.Once)?.due?.let { today.isAfter(it) } == true

    fun minAmount(): Int = metric.minPerDay

    /**
     * The largest amount: the metric's daily maximum for every day in the period (24 h a day for time); with a repeat
     * count, for every day of one day or week (CMB-07).
     */
    fun maxAmount(): Int = metric.maxPerDay * unitPeriod.maxDays

    /** CMB-07: what [amount] is for: one day or week of a repeat count, otherwise the whole [period]. */
    val unitPeriod: RulePeriod
        get() = when (repeat?.unit) {
            RepeatUnit.DAY -> RulePeriod.Daily
            RepeatUnit.WEEK -> RulePeriod.Weekly
            null -> period
        }

    /** [amount] in the metric's base unit: milliseconds for time, otherwise the amount itself. */
    val targetAmount: Long get() = amount * metric.baseUnitsPerAmount

    companion object {
        const val MIN_MINUTES = 1

        /** A whole day; longer periods allow this per day of the period. */
        const val MAX_MINUTES = 24 * 60

        /** CUS-01: the longest name of a custom goal. */
        const val MAX_NAME_LENGTH = 60

        /** CUS-08: [reminderMinute] for "any time in the shared reminder window". */
        const val REMINDER_ANY_TIME = -1

        /** CMB-01: a combined goal's amount: percent of its closest part, done at 100. */
        const val COMBINED_AMOUNT = 100

        /** Areas whose goals can be one-off ([RulePeriod.Once]): personal goals and combined goals (CMB-02). */
        private val ONE_OFF_DOMAINS = setOf(TrackingDomain.CUSTOM, TrackingDomain.COMBINED)
    }
}

enum class RuleProblem {
    AMOUNT_OUT_OF_RANGE,
    NO_ACTIVE_DAYS,
    NO_TARGET,
    INVALID_DATES,
    UNSUPPORTED_TYPE,

    /** CUS-01: a custom goal needs a name (1–60 characters). */
    NO_NAME,

    /** CUS-01: a custom goal's unit is too long or its step is out of range. */
    INVALID_UNIT,

    /** CUS-08: the reminder time is not a minute of the day. */
    INVALID_REMINDER,

    /**
     * CMB-01: a combined goal's parts: fewer than two while enabled, more than [RuleTarget.Combined.MAX_PARTS],
     * the same goal twice, a combined goal as a part, or a part that is not valid on its own.
     */
    INVALID_PARTS,

    /** CMB-07: a repeat count for a period it doesn't fit, or more days or weeks than the period has. */
    INVALID_REPEAT,
}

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

    /** CUS-01: what the user logged by hand for a custom goal: times done, or an amount in the goal's unit. */
    CUSTOM_COUNT(TrackingDomain.CUSTOM, 1, 1, MAX_CUSTOM_PER_DAY),

    /** CMB-01: percent of a combined goal's closest part; the amount is always [UsageRule.COMBINED_AMOUNT]. */
    COMBINED(TrackingDomain.COMBINED, 1, UsageRule.COMBINED_AMOUNT, UsageRule.COMBINED_AMOUNT),
    ;

    /** Progress is a duration in milliseconds (screen time, activity minutes). */
    val isTime: Boolean get() = baseUnitsPerAmount == MINUTE_MS
}

private const val MINUTE_MS = 60_000L
private const val MIN_STEPS = 100
private const val MAX_STEPS_PER_DAY = 100_000
private const val MAX_SESSIONS_PER_DAY = 10
private const val MAX_CUSTOM_PER_DAY = 10_000

/** The stretch of time a rule's amount is for. */
sealed interface RulePeriod {
    /** Every day (the rule's active days). */
    data object Daily : RulePeriod

    /** Each calendar week, following the week setting (ISO Monday start by default). */
    data object Weekly : RulePeriod

    /** Each calendar month. */
    data object Monthly : RulePeriod

    /** CMB-07: each calendar year. */
    data object Yearly : RulePeriod

    /** Once, from [start] to [end] inclusive, e.g. a two-week course. */
    data class Custom(val start: LocalDate, val end: LocalDate) : RulePeriod {
        val isValid: Boolean
            get() = !end.isBefore(start) && ChronoUnit.DAYS.between(start, end) < MAX_CUSTOM_DAYS
    }

    /**
     * CUS-01: a one-off goal from [start] until it is reached; [due] is the optional last day. Unlike [Custom] it has
     * no one-year cap, and it keeps running after [due] (then it is overdue) until reached or archived.
     */
    data class Once(val start: LocalDate, val due: LocalDate? = null) : RulePeriod {
        val isValid: Boolean get() = due == null || !due.isBefore(start)
    }

    /** Days in the longest instance of the period: limits the amount (7 × 24 h for a week). */
    val maxDays: Int
        get() = when (this) {
            Daily -> 1
            Weekly -> DAYS_IN_WEEK
            Monthly -> MAX_DAYS_IN_MONTH
            Yearly -> MAX_CUSTOM_DAYS
            is Custom -> if (isValid) (ChronoUnit.DAYS.between(start, end) + 1).toInt() else 1
            is Once -> MAX_CUSTOM_DAYS
        }

    /** The instance of the period that contains [today]; null when custom dates haven't started or have ended. */
    fun windowFor(today: LocalDate, weekFields: WeekFields = WeekFields.ISO): DateWindow? = when (this) {
        Daily -> DateWindow(today, today)

        Weekly -> {
            val start = today.with(weekFields.dayOfWeek(), 1)
            DateWindow(start, start.plusDays(DAYS_IN_WEEK - 1L))
        }

        Monthly -> YearMonth.from(today).let { DateWindow(it.atDay(1), it.atEndOfMonth()) }

        Yearly -> DateWindow(today.withDayOfYear(1), today.withDayOfYear(today.lengthOfYear()))

        is Custom -> DateWindow(start, end).takeIf { isValid && today in it }

        // From the start until the due day, or until today once overdue or without a due day.
        is Once -> if (today.isBefore(start)) null else DateWindow(start, maxOf(due ?: today, today))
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

    /**
     * CUS-01: a goal the user logs by hand. Its name is the rule's `targetLabel`. [unit] (AMOUNT only, e.g.
     * "glasses") is shown after numbers; [step] is what one tap on "+" adds; [icon] is an emoji (D9) or null.
     */
    data class Custom(
        val kind: CustomKind = CustomKind.CHECK,
        val unit: String? = null,
        val step: Int = 1,
        val icon: String? = null,
    ) : RuleTarget {
        override val metric: RuleMetric get() = RuleMetric.CUSTOM_COUNT

        val isValid: Boolean
            get() = step in 1..MAX_STEP && (unit?.length ?: 0) <= MAX_UNIT_LENGTH && (icon?.length ?: 0) <= MAX_ICON

        companion object {
            const val MAX_STEP = 1_000
            const val MAX_UNIT_LENGTH = 20

            /** An emoji can be several code units (flags, skin tones, joined sequences). */
            const val MAX_ICON = 16
        }
    }

    /**
     * CMB-01: met when either part is met (C1). [partUids] are other rules' uids in their order, linked live (C3):
     * editing a part's own goal changes the combined goal. A part is measured over the combined goal's window with its
     * own amount (C8). One part left (its other part was deleted) is a disabled draft.
     */
    data class Combined(val partUids: List<String>) : RuleTarget {
        override val metric: RuleMetric get() = RuleMetric.COMBINED

        /** Two different parts, or one or none while [enabled] is false (a draft). */
        fun isValid(enabled: Boolean): Boolean = partUids.size <= MAX_PARTS &&
            partUids.none { it.isBlank() } &&
            partUids.distinct().size == partUids.size &&
            (!enabled || partUids.size >= MIN_PARTS)

        companion object {
            const val MIN_PARTS = 2

            /** Two parts in v1; up to 4 later (CMB-01). */
            const val MAX_PARTS = 2
        }
    }

    /** Whether [app]'s minutes count toward this target (DET-05): its own rules, its category's, the total. */
    fun appliesTo(app: TrackedApp): Boolean = when (this) {
        is App -> packageName == app.packageName
        is CategoryTarget -> app.categoryId == categoryId
        TotalScreenTime -> !app.isExcluded
        NoTarget, is Fitness, is Custom, is Combined -> false
    }
}

/**
 * CMB-01: what keeps [parts] (resolved from the combined goal's part uids, null = not found) from being parts:
 * a missing goal, a combined goal, a goal that is not "at least", a repeat-count goal, a goal without a target, or
 * one that isn't valid on its own.
 * Parts may come from any area (C2). Empty = valid.
 */
fun combinedPartProblems(parts: List<UsageRule?>): Set<RuleProblem> {
    val invalid = parts.any { part ->
        part == null ||
            part.target is RuleTarget.Combined ||
            part.target == RuleTarget.NoTarget ||
            part.type != RuleType.MIN_GOAL ||
            part.repeat != null ||
            part.problems().isNotEmpty()
    }
    return if (invalid) setOf(RuleProblem.INVALID_PARTS) else emptySet()
}

/** CUS-01: how a custom goal is logged. */
enum class CustomKind {
    /** Done / not done; a weekly goal may ask for several times ("gym 3 times a week"). */
    CHECK,

    /** An amount in the goal's unit ("8 glasses", "20 pages"). */
    AMOUNT,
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
    /** CUS-10: custom goals: the last day with an entry in [window]; null for other rules or nothing logged. */
    val lastEntryDay: LocalDate? = null,
    /**
     * CMB-04: a combined goal's parts, each measured over this goal's [window] with its own amount, in order; empty for
     * other rules. A part without data ([hasData] false) is "not measured", never zero.
     */
    val parts: List<RuleProgress> = emptyList(),
    /** CMB-07: a repeat-count goal's days or weeks so far; null for other goals. */
    val repeat: RepeatProgress? = null,
) {
    /** CMB-04: the part that met the combined goal (the first one, if both did). */
    val metPart: RuleProgress? get() = parts.firstOrNull { it.status == RuleStatus.REACHED }

    /** CMB-04: the measured part closest to done: what the tile and ring show. */
    val closestPart: RuleProgress?
        get() = metPart ?: parts.filter { it.hasData }.maxByOrNull { it.fraction }

    val targetAmount: Long get() = rule.targetAmount
    val fraction: Float
        get() = when {
            repeat != null -> repeat.done.toFloat() / repeat.count
            targetAmount == 0L -> 0f
            else -> used.toFloat() / targetAmount
        }

    /** What's left before a cap is reached, or still needed for a minimum goal; 0 once past it. */
    val remaining: Long get() = (targetAmount - used).coerceAtLeast(0)

    /** For a goal over several days: what's still needed per remaining day, today included, rounded up. */
    val perDayToGo: Long
        get() = when {
            daysLeft <= 0 || remaining <= 0 -> remaining
            else -> (remaining + daysLeft - 1) / daysLeft
        }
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

    /** CUS-01: a one-off goal not reached by its due day; it keeps running until done or archived. */
    OVERDUE,
    ;

    /** Shown as a problem: a cap at 80 % or more, or an overdue one-off goal. */
    val needsAttention: Boolean get() = this == WARNING || this == EXCEEDED || this == OVERDUE
}
