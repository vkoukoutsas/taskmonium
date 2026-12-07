package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** CUS-14: what the Quick Settings tile shows: one personal goal, its name and how far along it is. */
data class GoalTileState(
    val ruleId: Long,
    val label: String,
    /** "5 of 8 glasses"; "Not done yet" / "Done" for a single check. */
    val subtitle: String,
    /** Reached in its current window: the tile shows it as inactive and a tap logs nothing. */
    val done: Boolean,
)

/**
 * CUS-14 (A-CUS-14): the Quick Settings tile logs one step of the first personal goal (in the user's order) that runs
 * today and isn't reached yet, through the same write path as the Goals tab and reminders ([LogCustomGoalUseCase]).
 * When every running goal is reached the tile shows the first one as done; with none running it is unavailable.
 *
 * REV-03: a repeat-count goal (CMB-07) is shown and logged as its current day or week, the same window the tap logs
 * into: "done" means today's (or this week's) amount is reached, and a daily-unit goal on a day it isn't active
 * doesn't run. Parts made inside a combined goal (`partOnly`, CMB-01) never get the tile.
 */
class GoalTileUseCase @Inject constructor(
    private val evaluateCustomGoals: EvaluateCustomGoalsUseCase,
    private val logCustomGoal: LogCustomGoalUseCase,
    private val timeSource: TimeSource,
) {
    suspend fun state(): GoalTileState? = pick(goals())

    /** Logs one step of the tile's goal and returns that goal's new state (the tile moves on at its next refresh). */
    suspend fun log(): GoalTileState? {
        val current = state()
        if (current == null || current.done) return current
        logCustomGoal.quickLog(current.ruleId, uncheck = false)
        return goals().firstOrNull { it.rule.id == current.ruleId }?.let(::stateOf) ?: state()
    }

    private suspend fun goals(): List<RuleProgress> =
        evaluateCustomGoals.currentUnits(ClockSnapshot(timeSource.nowMillis(), timeSource.zone())).first()

    companion object {
        private val notRunning = setOf(RuleStatus.PAUSED, RuleStatus.NOT_ACTIVE_TODAY)

        fun pick(goals: List<RuleProgress>): GoalTileState? {
            val running = goals.filter { !it.rule.partOnly && it.status !in notRunning && it.window != null }
            val chosen = running.firstOrNull { it.status != RuleStatus.REACHED } ?: running.firstOrNull()
            return chosen?.let(::stateOf)
        }

        fun stateOf(progress: RuleProgress): GoalTileState {
            val rule = progress.rule
            val done = progress.status == RuleStatus.REACHED
            val single = (rule.target as? RuleTarget.Custom)?.kind == CustomKind.CHECK && progress.targetAmount == 1L
            val subtitle = when {
                single && done -> "Done"
                single -> "Not done yet"
                else -> CustomNotificationTexts.numbers(progress)
            }
            val name = ObserveRuleProgressUseCase.describe(rule, emptyMap(), emptyMap()).name
            return GoalTileState(rule.id, name, subtitle, done)
        }
    }
}
