package com.vkoukoutsas.taskmonium.core.model

/**
 * GOAL-10: how one window of one goal ended, stored once the window is final (GOAL-20, C13) and never recomputed (C6).
 * A day without a stored result is unknown, which is different from [ResultStatus.NO_DATA].
 */
data class RuleResult(
    val ruleUid: String,
    val unit: ResultUnit,
    val window: DateWindow,
    val status: ResultStatus,
    /** What was measured, in the metric's base unit (milliseconds, steps, sessions, the custom unit); null = none. */
    val amount: Long?,
    /** The goal's amount for the window, in the same unit. */
    val target: Long?,
    /** CMB-04: the part that met a combined goal. */
    val metByPartUid: String? = null,
    /** The goal's definition when the result was made (JSON): type, metric, amount, period, days, parts, zone. */
    val definition: String,
    val source: ResultSource,
    val computedAtMs: Long,
) {
    /** A goal reached, or a limit kept. */
    val isSuccess: Boolean get() = status == ResultStatus.MET || status == ResultStatus.RESPECTED
}

/** [PERIOD]: the goal's own window (a day, a week, a month, custom dates). DAY and WEEK: repeat units (CMB-07). */
enum class ResultUnit { PERIOD, DAY, WEEK }

enum class ResultStatus {
    /** An "at least" goal reached. */
    MET,

    /** An "at least" goal not reached. */
    NOT_MET,

    /** A limit or "stay under" goal kept. */
    RESPECTED,

    /** A limit or "stay under" goal gone over. */
    OVER,

    /** Nothing could be measured (Health Connect had nothing for the window). */
    NO_DATA,

    /** The goal was off. */
    PAUSED,

    /** The goal didn't run then (another weekday, outside its dates). */
    INACTIVE,
}

/** FINAL: written when the window became final; BACKFILL: the one-time history (GOAL-18); RECALC: GOAL-19. */
enum class ResultSource { FINAL, BACKFILL, RECALC }

/** GOAL-18 / GOAL-19: the history calculation while it runs: [done] of [total] days. */
data class ResultsProgress(val done: Int, val total: Int, val source: ResultSource) {
    val percent: Int get() = if (total == 0) 100 else done * 100 / total
}
