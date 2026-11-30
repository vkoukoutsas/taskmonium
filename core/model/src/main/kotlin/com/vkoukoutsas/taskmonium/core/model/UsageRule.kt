package com.vkoukoutsas.taskmonium.core.model

import java.time.DayOfWeek

/**
 * A daily goal or limit (GOAL epic). Examples:
 *   - LIMIT     Entertainment   at most 1 h/day       -> warn at 80%, over at 100% (notifications: GOAL-06)
 *   - MAX_GOAL  Social category try to stay under 1 h -> soft: shown as progress, no interruption
 *   - MIN_GOAL  German learning at least 2 h/day      -> "reached" at 100%; also per app ("Duolingo ≥ 5 min")
 * App, category and total rules are evaluated independently (GOAL-09): the same minutes count for every rule.
 */
data class UsageRule(
    val id: Long,
    val target: RuleTarget,
    val type: RuleType,
    val minutesPerDay: Int,
    /** Days the rule applies to; e.g. weekdays only. */
    val activeDays: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val enabled: Boolean = true,
    /** Stable identity across edits, export and restore; assigned on first save. */
    val uid: String = "",
    /** The target's name when saved (app label, category name): shown when the target can't be resolved. */
    val targetLabel: String? = null,
) {
    /** What keeps this rule from being saved as it is (GOAL-02 / GOAL-11); empty = valid. */
    fun problems(): Set<RuleProblem> = buildSet {
        if (minutesPerDay !in MIN_MINUTES..MAX_MINUTES) add(RuleProblem.MINUTES_OUT_OF_RANGE)
        if (activeDays.isEmpty()) add(RuleProblem.NO_ACTIVE_DAYS)
        if (enabled && target == RuleTarget.NoTarget) add(RuleProblem.NO_TARGET)
    }

    val limitMillis: Long get() = minutesPerDay * 60_000L

    companion object {
        const val MIN_MINUTES = 1
        const val MAX_MINUTES = 24 * 60
    }
}

enum class RuleProblem { MINUTES_OUT_OF_RANGE, NO_ACTIVE_DAYS, NO_TARGET }

enum class RuleType {
    /** Hard cap: never exceed. Triggers warnings/notifications. */
    LIMIT,

    /** Soft cap: try to stay under. Progress only. */
    MAX_GOAL,

    /** Target: try to reach at least this much (e.g. a learning app or category). */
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

/** A rule evaluated against one day's usage. */
data class RuleProgress(val rule: UsageRule, val usedMillis: Long, val status: RuleStatus) {
    val limitMillis: Long get() = rule.limitMillis
    val fraction: Float get() = if (limitMillis == 0L) 0f else usedMillis.toFloat() / limitMillis

    /** Time left before a cap is reached, or still needed for a minimum goal; 0 once past it. */
    val remainingMillis: Long get() = (limitMillis - usedMillis).coerceAtLeast(0)
}

enum class RuleStatus {
    /** Disabled by the user, or a draft without a target (CAT-07). */
    PAUSED,
    NOT_ACTIVE_TODAY,
    ON_TRACK,
    WARNING,
    EXCEEDED,
    REACHED,
    ;

    /** Shown as a problem: a cap at 80 % or more. */
    val needsAttention: Boolean get() = this == WARNING || this == EXCEEDED
}
