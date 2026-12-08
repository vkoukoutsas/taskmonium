package com.vkoukoutsas.taskmonium.core.model

import java.time.LocalDate
import java.time.temporal.WeekFields

/**
 * GOAL-03 / CUS-11: a goal's history from its stored PERIOD results (GOAL-10): windows reached (or limits kept) in a
 * row. Paused, not-running and unmeasured windows neither count nor break a streak (A-STR-1); a missed one ends it.
 */
data class GoalHistory(
    /** Windows reached in a row up to the last stored one; 0 when the last one was missed. */
    val current: Int,
    val best: Int,
    /** Windows reached and windows that counted (reached or missed). */
    val reached: Int,
    val counted: Int,
    /** The last [Streaks.RECENT] windows, oldest first. */
    val recent: List<RuleResult>,
    /** CUS-11: every day of a daily goal with a result (empty for weekly and monthly goals). */
    val days: Map<LocalDate, DayMark> = emptyMap(),
    /** REV-23: the week the user chose in Settings, for the month calendar; null = the locale's. */
    val weekFields: WeekFields? = null,
    /** GOAL-20: windows that ended after the last stored one and are not final yet (shown as provisional). */
    val provisional: Int = 0,
) {
    companion object {
        val EMPTY = GoalHistory(0, 0, 0, 0, emptyList())
    }
}

object Streaks {
    const val RECENT = 14

    /** Neither counts nor breaks a streak. */
    fun isNeutral(status: ResultStatus): Boolean =
        status == ResultStatus.PAUSED || status == ResultStatus.INACTIVE || status == ResultStatus.NO_DATA

    /** The history of one goal; [results] are its PERIOD results in any order. */
    fun history(results: List<RuleResult>): GoalHistory {
        val ordered = results.filter { it.unit == ResultUnit.PERIOD }.sortedBy { it.window.last }
        var run = 0
        var best = 0
        ordered.filterNot { isNeutral(it.status) }.forEach { result ->
            run = if (result.isSuccess) run + 1 else 0
            best = maxOf(best, run)
        }
        val counted = ordered.count { !isNeutral(it.status) }
        return GoalHistory(
            current = run,
            best = best,
            reached = ordered.count { it.isSuccess },
            counted = counted,
            recent = ordered.takeLast(RECENT),
            days = MonthCalendar.marks(ordered),
        )
    }

    /** ACH-05: each run milestone ([Milestones.RUNS]) with the result that first reached it. */
    fun milestones(results: List<RuleResult>): List<Pair<Int, RuleResult>> {
        var run = 0
        val reached = mutableListOf<Pair<Int, RuleResult>>()
        results.filter { it.unit == ResultUnit.PERIOD && !isNeutral(it.status) }.sortedBy { it.window.last }
            .forEach { result ->
                run = if (result.isSuccess) run + 1 else 0
                if (run in Milestones.RUNS && reached.none { it.first == run }) reached += run to result
            }
        return reached
    }
}
