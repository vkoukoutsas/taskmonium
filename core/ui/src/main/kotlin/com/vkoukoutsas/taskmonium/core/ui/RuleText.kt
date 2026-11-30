package com.vkoukoutsas.taskmonium.core.ui

import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/** "Limit", "Stay under", "At least": the rule types as the editor names them. */
val RuleType.label: String
    get() = when (this) {
        RuleType.LIMIT -> "Limit"
        RuleType.MAX_GOAL -> "Stay under"
        RuleType.MIN_GOAL -> "At least"
    }

/** One line for a rule's amount: "At most 1h 00m a day", "Try to stay under 30m a day", "At least 2h 00m a day". */
fun ruleAmountText(rule: UsageRule): String {
    val amount = formatDuration(rule.limitMillis)
    return when (rule.type) {
        RuleType.LIMIT -> "At most $amount a day"
        RuleType.MAX_GOAL -> "Try to stay under $amount a day"
        RuleType.MIN_GOAL -> "At least $amount a day"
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
    "${formatDuration(progress.usedMillis)} of ${formatDuration(progress.limitMillis)}"

/** Short status for a progress row; null when the numbers say enough (on track). */
fun statusText(progress: RuleProgress): String? = when (progress.status) {
    RuleStatus.PAUSED -> "Paused"

    RuleStatus.NOT_ACTIVE_TODAY -> "Not active today"

    RuleStatus.WARNING -> "${formatDuration(progress.remainingMillis)} left"

    RuleStatus.EXCEEDED -> "Over by ${formatDuration(progress.usedMillis - progress.limitMillis)}"

    RuleStatus.REACHED -> "Reached"

    RuleStatus.ON_TRACK -> if (progress.rule.type == RuleType.MIN_GOAL) {
        "${formatDuration(progress.remainingMillis)} to go"
    } else {
        null
    }
}

private fun short(day: DayOfWeek, locale: Locale) = day.getDisplayName(TextStyle.SHORT, locale)

private const val WORKDAYS = 5
