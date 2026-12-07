package com.vkoukoutsas.taskmonium.core.model

import java.time.LocalDate

/**
 * CUS-03: one thing logged for a custom goal: [amount] (> 0) counted on the local [day] it is for (backdating moves
 * the day, not [loggedAtMillis]). [ruleUid] ties it to the goal across edits, export and restore.
 */
data class GoalEntry(
    val uid: String,
    val ruleUid: String,
    val day: LocalDate,
    val loggedAtMillis: Long,
    val amount: Int,
    val note: String? = null,
)

/** CUS-04: a custom goal's sum over a window, and the last day with an entry. */
data class GoalTotal(val total: Long, val lastDay: LocalDate)

/** A custom goal's name: its `targetLabel`, or a placeholder for a broken row. */
val UsageRule.customName: String get() = targetLabel?.takeIf { it.isNotBlank() } ?: TextsHolder.current.untitledGoal()

/** CUS-06: what one tap on the quick button adds: 1 for done / not done, otherwise the goal's step. */
val RuleTarget.Custom.quickAmount: Int get() = if (kind == CustomKind.CHECK) 1 else step

/** "1 glass", "+2 pages", "Done": what a quick log adds, for buttons, snackbars and TalkBack. */
fun RuleTarget.Custom.quickLabel(): String =
    if (kind == CustomKind.CHECK) TextsHolder.current.done() else "+${Amounts.custom(step.toLong(), this)}"
