package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.model.CombinedGoalTexts
import com.vkoukoutsas.taskmonium.core.model.Msg
import com.vkoukoutsas.taskmonium.core.model.formatAmount
import com.vkoukoutsas.taskmonium.core.model.text

/** CMB-05: the reminder of a combined goal: one notification for the goal, never one per part. */
internal object CombinedNotificationTexts {
    /** "5,000 steps or a ride today" and "So far 3,200 of 5,000 steps. Either one does it." */
    fun reminder(item: RuleProgressItem): Pair<String, String> {
        val title = CombinedGoalTexts.goal(item.parts.map(::partText), item.rule.period)
            .replaceFirstChar { it.uppercaseChar() }
        val closest = item.closestPart?.progress
        val soFar = closest?.takeIf { it.used > 0 }?.let {
            Msg.COMBINED_SO_FAR.text(it.rule.formatAmount(it.used), it.rule.formatAmount(it.targetAmount))
        }
        return title to listOfNotNull(soFar, Msg.COMBINED_EITHER.text()).joinToString(" ")
    }

    fun partText(part: RuleProgressItem): String = CombinedGoalTexts.part(part.rule, part.target.name)
}
