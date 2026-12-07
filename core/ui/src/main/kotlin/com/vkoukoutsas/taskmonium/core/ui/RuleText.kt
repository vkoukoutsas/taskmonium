package com.vkoukoutsas.taskmonium.core.ui

import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.amountSuffix
import com.vkoukoutsas.taskmonium.core.model.formatAmount
import com.vkoukoutsas.taskmonium.core.model.phrase
import com.vkoukoutsas.taskmonium.core.model.shortDate
import com.vkoukoutsas.taskmonium.core.model.summary
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * UX-11 (D-5): users see two aims, "At least" and "At most". Whether an "At most" goal alerts is a separate switch
 * ("Alert me when I get close"): LIMIT = at most with alerts, MAX_GOAL = at most without. Copy rules: DESIGN.md
 * "Words we use".
 */
val RuleType.label: String
    get() = when (this) {
        RuleType.LIMIT, RuleType.MAX_GOAL -> "At most"
        RuleType.MIN_GOAL -> "At least"
    }

/** UX-11: an "At most" goal that notifies at 80 % and 100 % (only these are called "limits" in copy). */
val RuleType.alerts: Boolean get() = this == RuleType.LIMIT

/**
 * One line for a goal's amount: "At most 1h 00m a day", "At most 30m a day", "At least 10h 00m a week",
 * "At least 5h 00m from 1 Dec to 14 Dec", "At least 8,000 steps a day", "At least 3 rides a week".
 */
fun ruleAmountText(rule: UsageRule): String {
    val amount = rule.formatAmount(rule.targetAmount)
    // CMB-07: "At least 8,000 steps on 5 days a week": the amount is for each day or week.
    val suffix = rule.repeat?.phrase(rule.period) ?: rule.period.amountSuffix()
    val custom = rule.target as? RuleTarget.Custom
    return when {
        // CMB-05: "Either of 2 goals, each day", "Either of 2 goals, on 9 Dec".
        rule.target is RuleTarget.Combined ->
            "Either of ${(rule.target as RuleTarget.Combined).partUids.size} goals, ${combinedSuffix(rule)}"

        custom != null && rule.type == RuleType.MIN_GOAL -> customGoalText(rule, custom, amount, suffix)

        rule.type != RuleType.MIN_GOAL -> "At most $amount $suffix"

        else -> "At least $amount $suffix"
    }
}

private fun combinedSuffix(rule: UsageRule): String = when (val period = rule.period) {
    RulePeriod.Daily -> "each day"
    RulePeriod.Weekly -> "each week"
    RulePeriod.Monthly -> "each month"
    RulePeriod.Yearly -> "each year"
    is RulePeriod.Custom -> period.amountSuffix()
    is RulePeriod.Once -> "on ${shortDate(period.start)}"
}

/** CUS-05: "Every day", "Once a week", "3 times a week", "By 5 Dec", "8 glasses a day", "100 books in total". */
private fun customGoalText(rule: UsageRule, custom: RuleTarget.Custom, amount: String, suffix: String): String {
    if (custom.kind != CustomKind.CHECK || rule.amount != 1) return "$amount $suffix"
    return when (val period = rule.period) {
        RulePeriod.Daily -> "Every day"
        RulePeriod.Weekly -> "Once a week"
        RulePeriod.Monthly -> "Once a month"
        RulePeriod.Yearly -> "Once a year"
        is RulePeriod.Custom -> "Once $suffix"
        is RulePeriod.Once -> period.due?.let { "By ${shortDate(it)}" } ?: "Once"
    }
}

/** CUS-01: a done / not-done goal asking for one time in its window: shown as a check box, not as "1 time". */
val UsageRule.isSingleCheck: Boolean
    get() = (target as? RuleTarget.Custom)?.kind == CustomKind.CHECK && amount == 1

/** "Every day", "Mon–Fri", "Weekends", or a list such as "Mon, Wed, Fri" (week order Monday first). */
fun activeDaysText(days: Set<DayOfWeek>, locale: Locale = Locale.getDefault()): String {
    val weekdays = DayOfWeek.entries.take(WORKDAYS).toSet()
    val weekend = DayOfWeek.entries.drop(WORKDAYS).toSet()
    return when (days) {
        DayOfWeek.entries.toSet() -> "Every day"
        weekdays -> "${short(DayOfWeek.MONDAY, locale)}–${short(DayOfWeek.FRIDAY, locale)}"
        weekend -> "Weekends"
        else -> DayOfWeek.entries.filter { it in days }.joinToString(", ") { short(it, locale) }
    }
}

/** "25m of 30m", "1h 05m of 2h 00m". */
fun progressText(progress: RuleProgress): String =
    "${progress.rule.formatAmount(progress.used)} of ${progress.rule.formatAmount(progress.targetAmount)}"

/** Short status for a progress row; null when the numbers say enough (on track). */
fun statusText(progress: RuleProgress, today: LocalDate = LocalDate.now()): String? {
    // CMB-07: "3 of 5 days · 4 days left", "No longer possible this week".
    val repeat = progress.repeat
    if (repeat != null && progress.status != RuleStatus.PAUSED) return repeat.summary(progress.rule.period)
    return plainStatusText(progress, today)
}

@Suppress("CyclomaticComplexMethod") // one text per status and period
private fun plainStatusText(progress: RuleProgress, today: LocalDate): String? = when (progress.status) {
    RuleStatus.PAUSED -> "Paused"

    RuleStatus.NOT_ACTIVE_TODAY -> when (val period = progress.rule.period) {
        is RulePeriod.Custom -> if (today.isBefore(period.start)) "Starts ${shortDate(period.start)}" else "Ended"

        is RulePeriod.Once -> when {
            today.isBefore(period.start) -> "Starts ${shortDate(period.start)}"

            // CMB-02: a dated combined goal whose day passed without either part met.
            progress.rule.target is RuleTarget.Combined -> "Missed"

            else -> "Ended"
        }

        else -> "Not today"
    }

    RuleStatus.WARNING -> "${progress.rule.formatAmount(progress.remaining)} left"

    RuleStatus.EXCEEDED -> "Over by ${progress.rule.formatAmount(progress.used - progress.targetAmount)}"

    RuleStatus.REACHED -> if (progress.rule.isSingleCheck) "Done" else "Reached"

    RuleStatus.OVERDUE -> overdueText(progress.rule, today)

    RuleStatus.ON_TRACK -> when {
        progress.rule.type != RuleType.MIN_GOAL -> null

        progress.rule.target is RuleTarget.Combined -> if (progress.hasData) "Either one counts" else "No data yet"

        // A goal over several days: what it takes per day from here, so a low day can be made up later.
        // Fitness: no step in Health Connect yet is "no data", not "0 steps".
        !progress.hasData -> "No data yet"

        // CUS-01: a check box needs no numbers; a one-off names its due day instead of a daily pace.
        progress.rule.isSingleCheck -> (progress.rule.period as? RulePeriod.Once)?.due
            ?.let { "Due ${shortDate(it)}" } ?: "Not done yet"

        progress.rule.period is RulePeriod.Once -> listOfNotNull(
            "${progress.rule.formatAmount(progress.remaining)} to go",
            (progress.rule.period as RulePeriod.Once).due?.let { "due ${shortDate(it)}" },
        ).joinToString(" · ")

        progress.daysLeft > 1 ->
            "${progress.rule.formatAmount(progress.remaining)} to go · about " +
                "${progress.rule.formatAmount(progress.perDayToGo)} a day for ${progress.daysLeft} days"

        else -> "${progress.rule.formatAmount(progress.remaining)} to go"
    }
}

/** "Overdue since yesterday", "Overdue by 3 days". */
private fun overdueText(rule: UsageRule, today: LocalDate): String {
    val due = (rule.period as? RulePeriod.Once)?.due ?: return "Overdue"
    val days = ChronoUnit.DAYS.between(due, today)
    return if (days <= 1) "Overdue since yesterday" else "Overdue by $days days"
}

private fun short(day: DayOfWeek, locale: Locale) = day.getDisplayName(TextStyle.SHORT, locale)

private const val WORKDAYS = 5
