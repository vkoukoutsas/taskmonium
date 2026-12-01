package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.model.Amounts
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.formatAmount
import com.vkoukoutsas.taskmonium.core.model.shortDate
import com.vkoukoutsas.taskmonium.core.model.windowPhrase
import java.time.LocalDate

/** CUS-08: reminder texts for custom goals ("Time for Vitamin D", "Water: 5 of 8 glasses today"). */
internal object CustomNotificationTexts {
    fun reminder(item: RuleProgressItem, today: LocalDate): Pair<String, String> {
        val progress = item.progress
        val rule = progress.rule
        val name = item.target.name
        val target = rule.target as RuleTarget.Custom
        val window = rule.period.windowPhrase()
        val due = (rule.period as? RulePeriod.Once)?.due
        val single = target.kind == CustomKind.CHECK && progress.targetAmount == 1L
        val dueLine = when (due) {
            null -> null
            today -> "It's due today."
            today.plusDays(1) -> "It's due tomorrow."
            else -> "Due ${shortDate(due)}."
        }
        val goal = "Goal: ${rule.formatAmount(progress.targetAmount)} $window."
        val toGo = "${rule.formatAmount(progress.remaining)} to go $window."
        return when {
            single -> "Time for $name" to (dueLine ?: "Not done $window yet.")
            progress.used <= 0 -> "Time for $name" to listOfNotNull(goal, dueLine).joinToString(" ")
            else -> "$name: ${numbers(progress)}" to listOfNotNull(toGo, dueLine).joinToString(" ")
        }
    }

    /** CUS-09: after the notification's action: "Done. Nice work!" or "Logged. 6 of 8 glasses." */
    fun logged(item: RuleProgressItem): Pair<String, String> {
        val progress = item.progress
        val rule = progress.rule
        val single = (rule.target as? RuleTarget.Custom)?.kind == CustomKind.CHECK && progress.targetAmount == 1L
        val numbers = numbers(progress)
        val text = when {
            single -> "Done. Nice work!"
            progress.used >= progress.targetAmount -> "Logged. Goal reached: $numbers."
            else -> "Logged. $numbers."
        }
        return item.target.name to text
    }

    /** "5 of 8 glasses": the unit once, after the goal. */
    private fun numbers(progress: RuleProgress): String {
        val used = Amounts.format(RuleMetric.CUSTOM_COUNT, progress.used)
        return "$used of ${progress.rule.formatAmount(progress.targetAmount)}"
    }

    fun overdue(item: RuleProgressItem): Pair<String, String> {
        val due = (item.rule.period as? RulePeriod.Once)?.due
        return "${item.target.name} is overdue" to
            (due?.let { "It was due ${shortDate(it)}. Still to do: " } ?: "Still to do: ") +
            item.rule.formatAmount(item.progress.remaining) + "."
    }
}
