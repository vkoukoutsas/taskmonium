package com.vkoukoutsas.taskmonium.core.model

import java.time.DayOfWeek

/**
 * A daily goal or limit (GOAL epic). Examples:
 *   - LIMIT     Instagram       at most 30 min/day   -> warn at 80%, notify at 100%, optionally block (GOAL-07)
 *   - MAX_GOAL  Social category try to stay under 1 h -> soft: shown as progress, no interruption
 *   - MIN_GOAL  Duolingo        at least 15 min/day   -> "goal reached" celebration, streaks (GOAL-08)
 */
data class UsageRule(
    val id: Long,
    val target: RuleTarget,
    val type: RuleType,
    val minutesPerDay: Int,
    /** Days the rule applies to; e.g. weekdays only. */
    val activeDays: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val enabled: Boolean = true,
)

enum class RuleType {
    /** Hard cap: never exceed. Triggers warnings/notifications. */
    LIMIT,

    /** Soft cap: try to stay under. Progress only. */
    MAX_GOAL,

    /** Target: try to reach at least this much (e.g. a learning app). */
    MIN_GOAL,
}

sealed interface RuleTarget {
    data class App(val packageName: String) : RuleTarget
    data class CategoryTarget(val categoryId: Long) : RuleTarget
    data object TotalScreenTime : RuleTarget
}

/** A rule evaluated against today's usage. */
data class RuleProgress(
    val rule: UsageRule,
    val usedMillis: Long,
    val status: RuleStatus,
) {
    val limitMillis: Long get() = rule.minutesPerDay * 60_000L
    val fraction: Float get() = if (limitMillis == 0L) 0f else usedMillis.toFloat() / limitMillis
}

enum class RuleStatus { NOT_ACTIVE_TODAY, ON_TRACK, WARNING, EXCEEDED, REACHED }
