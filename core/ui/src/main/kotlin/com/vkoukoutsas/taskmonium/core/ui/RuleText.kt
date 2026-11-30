package com.vkoukoutsas.taskmonium.core.ui

import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.amountSuffix
import com.vkoukoutsas.taskmonium.core.model.formatAmount
import com.vkoukoutsas.taskmonium.core.model.shortDate
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** "Limit", "Stay under", "At least": the rule types as the editor names them. */
val RuleType.label: String
    get() = when (this) {
        RuleType.LIMIT -> "Limit"
        RuleType.MAX_GOAL -> "Stay under"
        RuleType.MIN_GOAL -> "At least"
    }

/**
 * One line for a rule's amount: "At most 1h 00m a day", "Try to stay under 30m a day", "At least 10h 00m a week",
 * "At least 5h 00m from 1 Dec to 14 Dec", "At least 8,000 steps a day", "At least 3 rides a week".
 */
fun ruleAmountText(rule: UsageRule): String {
    val amount = rule.formatAmount(rule.targetAmount)
    val suffix = rule.period.amountSuffix()
    return when (rule.type) {
        RuleType.LIMIT -> "At most $amount $suffix"
        RuleType.MAX_GOAL -> "Try to stay under $amount $suffix"
        RuleType.MIN_GOAL -> "At least $amount $suffix"
    }
}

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
fun statusText(progress: RuleProgress, today: LocalDate = LocalDate.now()): String? = when (progress.status) {
    RuleStatus.PAUSED -> "Paused"

    RuleStatus.NOT_ACTIVE_TODAY -> when (val period = progress.rule.period) {
        is RulePeriod.Custom -> if (today.isBefore(period.start)) "Starts ${shortDate(period.start)}" else "Ended"
        else -> "Not active today"
    }

    RuleStatus.WARNING -> "${progress.rule.formatAmount(progress.remaining)} left"

    RuleStatus.EXCEEDED -> "Over by ${progress.rule.formatAmount(progress.used - progress.targetAmount)}"

    RuleStatus.REACHED -> "Reached"

    RuleStatus.ON_TRACK -> when {
        progress.rule.type != RuleType.MIN_GOAL -> null

        // A goal over several days: what it takes per day from here, so a low day can be made up later.
        // Fitness: no step in Health Connect yet is "no data", not "0 steps".
        !progress.hasData -> "No data yet"

        progress.daysLeft > 1 ->
            "${progress.rule.formatAmount(progress.remaining)} to go · about " +
                "${progress.rule.formatAmount(progress.perDayToGo)} a day for ${progress.daysLeft} days"

        else -> "${progress.rule.formatAmount(progress.remaining)} to go"
    }
}

private fun short(day: DayOfWeek, locale: Locale) = day.getDisplayName(TextStyle.SHORT, locale)

private const val WORKDAYS = 5
