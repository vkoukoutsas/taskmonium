package com.vkoukoutsas.taskmonium.core.model

import java.time.LocalDate

/** ACH-01: what an achievement counts. */
enum class AchievementKind {
    /** ACH-02: a goal's windows reached, or a limit kept (A3). */
    COMPLETIONS,

    /** ACH-03: days on which every goal of a scope was met (A5, A6). */
    PERFECT_DAYS,
    PERFECT_WEEKS,
    PERFECT_MONTHS,

    /** ACH-03: perfect days in a row ("best run"). */
    PERFECT_RUN,

    /** ACH-05: a goal's windows reached in a row. */
    STREAK,
}

/** ACH-03 (A5): what a perfect period covers. */
enum class AchievementScope {
    /** One goal (COMPLETIONS, STREAK). */
    RULE,
    SCREEN_TIME,
    FITNESS,
    PERSONAL,
    COMBINED,

    /** A screen-time category: goals on it or on its apps. */
    CATEGORY,

    /** A goal group the user made (ACH-07). */
    GROUP,

    /** Every goal. */
    TOTAL,
}

/**
 * ACH-01: an achievement, earned once and kept (A1). [ruleName] and [scopeName] are copied when earned, so it still
 * reads well after the goal, category or group is renamed or deleted.
 */
data class Achievement(
    val kind: AchievementKind,
    val scope: AchievementScope,
    val threshold: Int,
    val earnedDay: LocalDate,
    val source: ResultSource,
    val ruleUid: String? = null,
    val ruleName: String? = null,
    /** Category id or group uid. */
    val scopeRef: String? = null,
    val scopeName: String? = null,
    val uid: String = "",
    val earnedAtMs: Long = 0,
    val celebrated: Boolean = false,
) {
    /** What identifies it: earned at most once (A1). */
    val key: String get() = listOf(kind, ruleUid.orEmpty(), scope, scopeRef.orEmpty(), threshold).joinToString("|")
}

/** ACH-02 (A2) and ACH-05: the milestones. */
object Milestones {
    private val FIRST = listOf(1, 5, 10, 15, 20, 25, 30, 40, 50, 75, 100)
    private const val EVERY_AFTER = 50

    /** ACH-05: runs and streaks. */
    val RUNS = listOf(3, 7, 14, 30, 100)

    /** 1, 5, 10, 15, 20, 25, 30, 40, 50, 75, 100, then every 50 (A2): the ones [count] has reached. */
    fun reached(count: Int): List<Int> = if (count <= FIRST.last()) {
        FIRST.filter { it <= count }
    } else {
        FIRST + ((FIRST.last() + EVERY_AFTER)..count step EVERY_AFTER).toList()
    }

    /** The next milestone after [count]. */
    fun next(count: Int): Int = FIRST.firstOrNull { it > count }
        ?: ((count - FIRST.last()) / EVERY_AFTER + 1) * EVERY_AFTER + FIRST.last()

    /** ACH-05: the run milestones [length] has reached. */
    fun runsReached(length: Int): List<Int> = RUNS.filter { it <= length }
}

/** ACH-07: a group of goals the user named ("Morning routine"); goals from any area, a goal in several groups. */
data class GoalGroup(
    val uid: String,
    val name: String,
    val icon: String? = null,
    val ruleUids: Set<String> = emptySet(),
    val createdAtMs: Long = 0,
) {
    companion object {
        const val MAX_NAME_LENGTH = 40
    }
}
