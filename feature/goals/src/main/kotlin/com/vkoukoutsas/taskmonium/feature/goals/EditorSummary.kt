package com.vkoukoutsas.taskmonium.feature.goals

import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.ui.activeDaysText
import com.vkoukoutsas.taskmonium.core.ui.alerts
import com.vkoukoutsas.taskmonium.core.ui.ruleAmountText
import java.time.DayOfWeek
import java.util.Locale

// Direction C (D-5, UX-10 A): the editor shows the essentials and folds the rest into "More options". One summary
// line replaces the per-chip hint paragraphs and names every current setting, including folded ones.

/**
 * "At most 1h 00m a day · alerts at 80 % and 100 %", "Every day · only Mon–Fri · daily reminder",
 * "At least 8,000 steps a day · paused".
 */
internal fun editorSummary(form: RuleForm, locale: Locale = Locale.getDefault()): String {
    val rule = UsageRule(
        id = 0,
        target = form.target ?: RuleTarget.TotalScreenTime,
        type = form.type,
        amount = form.amount,
        activeDays = form.days,
        enabled = form.enabled,
        period = form.period,
        reminderMinute = form.reminderMinute,
        targetLabel = form.name,
        repeat = form.repeat,
    )
    return listOfNotNull(
        ruleAmountText(rule),
        form.days.takeIf {
            (form.period == RulePeriod.Daily || form.repeat != null) && it != ALL_DAYS && it.isNotEmpty()
        }
            ?.let { "only ${activeDaysText(it, locale)}" },
        "alerts at 80 % and 100 %".takeIf { form.type.alerts && form.custom == null },
        "daily reminder".takeIf {
            form.custom != null && form.type == RuleType.MIN_GOAL && form.reminderMinute != null
        },
        "paused".takeUnless { form.enabled },
    ).joinToString(" · ")
}

/**
 * Whether "More options" starts open: the goal uses a setting that lives there (some days only, paused, a personal
 * "At most" goal, a reminder or a "+" step other than 1), so editing never hides what is set.
 */
internal fun usesMoreOptions(form: RuleForm): Boolean {
    val custom = form.custom
    return form.days != ALL_DAYS ||
        !form.enabled ||
        (custom != null && (form.type != RuleType.MIN_GOAL || form.reminderMinute != null || custom.step != 1))
}

private val ALL_DAYS = DayOfWeek.entries.toSet()
