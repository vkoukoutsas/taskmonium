package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.model.Amounts
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.Msg
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.TextsHolder
import com.vkoukoutsas.taskmonium.core.model.formatAmount
import com.vkoukoutsas.taskmonium.core.model.shortDate
import com.vkoukoutsas.taskmonium.core.model.text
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
            today -> Msg.CUSTOM_DUE_TODAY.text()
            today.plusDays(1) -> Msg.CUSTOM_DUE_TOMORROW.text()
            else -> Msg.CUSTOM_DUE_ON.text(shortDate(due))
        }
        val goal = Msg.CUSTOM_GOAL.text(rule.formatAmount(progress.targetAmount), window)
        val toGo = Msg.CUSTOM_TO_GO.text(rule.formatAmount(progress.remaining), window)
        return when {
            single -> Msg.TIME_FOR.text(name) to (dueLine ?: Msg.CUSTOM_NOT_DONE.text(window))

            progress.used <= 0 -> Msg.TIME_FOR.text(name) to listOfNotNull(goal, dueLine).joinToString(" ")

            else -> TextsHolder.current.namedAmount(name, numbers(progress)) to
                listOfNotNull(toGo, dueLine).joinToString(" ")
        }
    }

    /** CUS-09: after the notification's action: "Done. Nice work!" or "Logged. 6 of 8 glasses." */
    fun logged(item: RuleProgressItem): Pair<String, String> {
        val progress = item.progress
        val rule = progress.rule
        val single = (rule.target as? RuleTarget.Custom)?.kind == CustomKind.CHECK && progress.targetAmount == 1L
        val numbers = numbers(progress)
        val text = when {
            single -> Msg.CUSTOM_LOGGED_DONE.text()
            progress.used >= progress.targetAmount -> Msg.CUSTOM_LOGGED_REACHED.text(numbers)
            else -> Msg.CUSTOM_LOGGED.text(numbers)
        }
        return item.target.name to text
    }

    /** "5 of 8 glasses": the unit once, after the goal. */
    fun numbers(progress: RuleProgress): String {
        val used = Amounts.format(RuleMetric.CUSTOM_COUNT, progress.used)
        return TextsHolder.current.amountOf(used, progress.rule.formatAmount(progress.targetAmount))
    }

    fun overdue(item: RuleProgressItem): Pair<String, String> {
        val due = (item.rule.period as? RulePeriod.Once)?.due
        val toDo = item.rule.formatAmount(item.progress.remaining)
        return Msg.CUSTOM_OVERDUE_TITLE.text(item.target.name) to
            (due?.let { Msg.CUSTOM_OVERDUE_DUE.text(shortDate(it), toDo) } ?: Msg.CUSTOM_OVERDUE.text(toDo))
    }
}
