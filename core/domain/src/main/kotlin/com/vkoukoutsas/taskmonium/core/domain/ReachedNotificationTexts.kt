package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.model.Amounts
import com.vkoukoutsas.taskmonium.core.model.Msg
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.formatAmount
import com.vkoukoutsas.taskmonium.core.model.text
import com.vkoukoutsas.taskmonium.core.model.windowPhrase

/**
 * FIT-14 / GOAL-08: "Goal reached: Duolingo" with what did it ("15 min today. Well done!"). A combined goal names its
 * goal and tells the amount of the part that was met.
 */
internal object ReachedNotificationTexts {
    fun reached(item: RuleProgressItem): Pair<String, String> {
        val title = Msg.GOAL_REACHED_TITLE.text(item.target.name)
        val progress = item.progress.metPart ?: item.progress
        val rule = progress.rule
        val window = item.rule.period.windowPhrase()
        val text = when (rule.metric) {
            RuleMetric.STEPS -> Msg.FIT_REACHED_STEPS.text(Amounts.steps(progress.used), window)
            else -> Msg.GOAL_REACHED_TEXT.text(rule.formatAmount(progress.used), window)
        }
        return title to text
    }
}
