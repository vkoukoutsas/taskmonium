@file:Suppress("TooManyFunctions") // localized rule, repeat and status formatting helpers

package com.vkoukoutsas.taskmonium.core.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalResources
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.Amounts
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RepeatProgress
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.shortDate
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
@get:StringRes
val RuleType.labelRes: Int
    get() = when (this) {
        RuleType.LIMIT, RuleType.MAX_GOAL -> R.string.ui_rule_at_most
        RuleType.MIN_GOAL -> R.string.ui_rule_at_least
    }

/** UX-11: an "At most" goal that notifies at 80 % and 100 % (only these are called "limits" in copy). */
val RuleType.alerts: Boolean get() = this == RuleType.LIMIT

/** Localized [Amounts.format]: "1h 05m", "8,412 steps", "3 rides". */
fun formatAmount(res: Resources, metric: RuleMetric, value: Long, group: ActivityGroup? = null): String {
    val locale = res.locale
    val qty = pluralQuantity(value)
    val num = Amounts.number(value, locale)
    return when (metric) {
        RuleMetric.SCREEN_TIME, RuleMetric.ACTIVITY_MINUTES -> formatDuration(value)

        RuleMetric.STEPS -> res.getQuantityString(R.plurals.ui_steps, qty, num)

        RuleMetric.ACTIVITY_SESSIONS -> res.getQuantityString(
            when (group) {
                ActivityGroup.CYCLING -> R.plurals.ui_rides
                ActivityGroup.WALKING_HIKING -> R.plurals.ui_walks
                null -> R.plurals.ui_activities
            },
            qty,
            num,
        )

        RuleMetric.CUSTOM_COUNT -> num

        RuleMetric.COMBINED -> res.getString(R.string.ui_percent, num)
    }
}

/** Localized [UsageRule.formatAmount]: "45m", "8,412 steps", "2 rides", "1 time", "8 glasses". */
fun formatAmount(res: Resources, rule: UsageRule, value: Long): String {
    val target = rule.target
    if (target !is RuleTarget.Custom) {
        return formatAmount(res, rule.metric, value, (target as? RuleTarget.Fitness)?.group)
    }
    val locale = res.locale
    val num = Amounts.number(value, locale)
    return if (target.kind == CustomKind.CHECK) {
        res.getQuantityString(R.plurals.ui_times, pluralQuantity(value), num)
    } else {
        listOfNotNull(num, target.unit?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" ")
    }
}

private fun pluralQuantity(value: Long): Int = value.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

/** Localized "a day", "a week", "a month", "from 1 Dec to 14 Dec". */
fun RulePeriod.amountSuffix(res: Resources): String {
    val locale = res.locale
    return when (this) {
        RulePeriod.Daily -> res.getString(R.string.ui_suffix_day)

        RulePeriod.Weekly -> res.getString(R.string.ui_suffix_week)

        RulePeriod.Monthly -> res.getString(R.string.ui_suffix_month)

        RulePeriod.Yearly -> res.getString(R.string.ui_suffix_year)

        is RulePeriod.Custom -> res.getString(
            R.string.ui_suffix_custom,
            shortDate(start, locale),
            shortDate(end, locale),
        )

        is RulePeriod.Once -> due?.let {
            res.getString(R.string.ui_suffix_by_date, shortDate(it, locale))
        } ?: res.getString(R.string.ui_suffix_in_total)
    }
}

/** Localized "today", "this week", "this month", "by 14 Dec", "so far". */
fun RulePeriod.windowPhrase(res: Resources): String {
    val locale = res.locale
    return when (this) {
        RulePeriod.Daily -> res.getString(R.string.ui_window_today)

        RulePeriod.Weekly -> res.getString(R.string.ui_window_this_week)

        RulePeriod.Monthly -> res.getString(R.string.ui_window_this_month)

        RulePeriod.Yearly -> res.getString(R.string.ui_window_this_year)

        is RulePeriod.Custom -> res.getString(R.string.ui_suffix_by_date, shortDate(end, locale))

        is RulePeriod.Once -> due?.let {
            res.getString(R.string.ui_suffix_by_date, shortDate(it, locale))
        } ?: res.getString(R.string.ui_window_so_far)
    }
}

/** Localized "on 5 days a week", "in 3 weeks a month". */
fun RuleRepeat.phrase(res: Resources, period: RulePeriod): String = res.getQuantityString(
    if (unit == RepeatUnit.DAY) R.plurals.ui_repeat_on_days else R.plurals.ui_repeat_in_weeks,
    count,
    count,
    period.amountSuffix(res),
)

/** Localized "3 of 5 days · 4 days left", "No longer possible this week", "Done: 5 of 5 days". */
fun RepeatProgress.summary(res: Resources, period: RulePeriod): String = when {
    isMet -> res.getQuantityString(
        if (unit == RepeatUnit.DAY) R.plurals.ui_repeat_done_days else R.plurals.ui_repeat_done_weeks,
        count,
        done,
        count,
    )

    !isPossible -> res.getString(R.string.ui_repeat_impossible, period.windowPhrase(res))

    else -> {
        val leftText = res.getQuantityString(
            if (unit == RepeatUnit.DAY) R.plurals.ui_days_left else R.plurals.ui_weeks_left,
            left,
            left,
        )
        res.getQuantityString(
            if (unit == RepeatUnit.DAY) R.plurals.ui_repeat_progress_days else R.plurals.ui_repeat_progress_weeks,
            count,
            done,
            count,
            leftText,
        )
    }
}

/** Localized combined goal part: "5,000 steps", "a ride", "30m of cycling", "20m of Duolingo", "Water: 8 glasses". */
@Suppress("CyclomaticComplexMethod")
fun combinedPartText(res: Resources, rule: UsageRule, name: String): String {
    val target = rule.target
    val amount = formatAmount(res, rule, rule.targetAmount)
    return when {
        target is RuleTarget.Fitness && target.metric == RuleMetric.ACTIVITY_SESSIONS && rule.amount == 1 ->
            oneActivityText(res, target.group)

        target is RuleTarget.Fitness && target.metric == RuleMetric.STEPS -> amount

        target is RuleTarget.Fitness && target.metric == RuleMetric.ACTIVITY_SESSIONS -> amount

        target is RuleTarget.Custom && target.kind == CustomKind.CHECK && rule.amount == 1 -> name

        target is RuleTarget.Custom -> res.getString(R.string.ui_combined_custom_part, name, amount)

        rule.metric.isTime -> {
            val targetName = if (target is RuleTarget.Fitness) name.lowercase(res.locale) else name
            res.getString(R.string.ui_combined_time_part, amount, targetName)
        }

        else -> name
    }
}

private fun oneActivityText(res: Resources, group: ActivityGroup?): String = res.getString(
    when (group) {
        ActivityGroup.CYCLING -> R.string.ui_combined_one_ride
        ActivityGroup.WALKING_HIKING -> R.string.ui_combined_one_walk
        null -> R.string.ui_combined_one_activity
    },
)

/** Localized "5,000 steps or a ride today", "… on 9 Dec". */
fun combinedGoalText(res: Resources, parts: List<String>, period: RulePeriod): String {
    val window = when {
        period is RulePeriod.Once && period.due == period.start ->
            res.getString(R.string.ui_combined_on_date, shortDate(period.start, res.locale))

        else -> period.windowPhrase(res)
    }
    return res.getString(R.string.ui_combined_goal, parts.joinToString(" ${res.getString(R.string.ui_or)} "), window)
}

/**
 * One line for a goal's amount: "At most 1h 00m a day", "At most 30m a day", "At least 10h 00m a week",
 * "At least 5h 00m from 1 Dec to 14 Dec", "At least 8,000 steps a day", "At least 3 rides a week".
 */
fun ruleAmountText(res: Resources, rule: UsageRule): String {
    val amount = formatAmount(res, rule, rule.targetAmount)
    // CMB-07: "At least 8,000 steps on 5 days a week": the amount is for each day or week.
    val suffix = rule.repeat?.phrase(res, rule.period) ?: rule.period.amountSuffix(res)
    val custom = rule.target as? RuleTarget.Custom
    return when {
        // CMB-05: "Either of 2 goals, each day", "Either of 2 goals, on 9 Dec".
        rule.target is RuleTarget.Combined -> res.getString(
            R.string.ui_rule_either_of,
            (rule.target as RuleTarget.Combined).partUids.size,
            combinedSuffix(res, rule),
        )

        custom != null && rule.type == RuleType.MIN_GOAL -> customGoalText(res, rule, custom, amount, suffix)

        rule.type != RuleType.MIN_GOAL -> res.getString(R.string.ui_rule_amount_at_most, amount, suffix)

        else -> res.getString(R.string.ui_rule_amount_at_least, amount, suffix)
    }
}

/** Composable convenience overload for [ruleAmountText]. */
@Composable
@ReadOnlyComposable
fun ruleAmountText(rule: UsageRule): String = ruleAmountText(LocalResources.current, rule)

private fun combinedSuffix(res: Resources, rule: UsageRule): String = when (val period = rule.period) {
    RulePeriod.Daily -> res.getString(R.string.ui_combined_each_day)
    RulePeriod.Weekly -> res.getString(R.string.ui_combined_each_week)
    RulePeriod.Monthly -> res.getString(R.string.ui_combined_each_month)
    RulePeriod.Yearly -> res.getString(R.string.ui_combined_each_year)
    is RulePeriod.Custom -> period.amountSuffix(res)
    is RulePeriod.Once -> res.getString(R.string.ui_combined_on_date, shortDate(period.start, res.locale))
}

/** CUS-05: "Every day", "Once a week", "3 times a week", "By 5 Dec", "8 glasses a day", "100 books in total". */
private fun customGoalText(
    res: Resources,
    rule: UsageRule,
    custom: RuleTarget.Custom,
    amount: String,
    suffix: String,
): String {
    if (custom.kind != CustomKind.CHECK || rule.amount != 1) return "$amount $suffix"
    return when (val period = rule.period) {
        RulePeriod.Daily -> res.getString(R.string.ui_custom_every_day)

        RulePeriod.Weekly -> res.getString(R.string.ui_custom_once_week)

        RulePeriod.Monthly -> res.getString(R.string.ui_custom_once_month)

        RulePeriod.Yearly -> res.getString(R.string.ui_custom_once_year)

        is RulePeriod.Custom -> res.getString(R.string.ui_custom_once_custom, suffix)

        is RulePeriod.Once -> period.due?.let {
            res.getString(R.string.ui_custom_by_date, shortDate(it, res.locale))
        } ?: res.getString(R.string.ui_custom_once)
    }
}

/** CUS-01: a done / not-done goal asking for one time in its window: shown as a check box, not as "1 time". */
val UsageRule.isSingleCheck: Boolean
    get() = (target as? RuleTarget.Custom)?.kind == CustomKind.CHECK && amount == 1

/** "Every day", "Mon–Fri", "Weekends", or a list such as "Mon, Wed, Fri" (week order Monday first). */
fun activeDaysText(res: Resources, days: Set<DayOfWeek>): String {
    val locale = res.locale
    val weekdays = DayOfWeek.entries.take(WORKDAYS).toSet()
    val weekend = DayOfWeek.entries.drop(WORKDAYS).toSet()
    return when (days) {
        DayOfWeek.entries.toSet() -> res.getString(R.string.ui_custom_every_day)
        weekdays -> "${short(DayOfWeek.MONDAY, locale)}–${short(DayOfWeek.FRIDAY, locale)}"
        weekend -> res.getString(R.string.ui_weekends)
        else -> DayOfWeek.entries.filter { it in days }.joinToString(", ") { short(it, locale) }
    }
}

/** "25m of 30m", "1h 05m of 2h 00m". */
fun progressText(res: Resources, progress: RuleProgress): String = res.getString(
    R.string.ui_amount_of_target,
    formatAmount(res, progress.rule, progress.used),
    formatAmount(res, progress.rule, progress.targetAmount),
)

/** Short status for a progress row; null when the numbers say enough (on track). */
fun statusText(res: Resources, progress: RuleProgress, today: LocalDate = LocalDate.now()): String? {
    // CMB-07: "3 of 5 days · 4 days left", "No longer possible this week".
    val repeat = progress.repeat
    if (repeat != null && progress.status != RuleStatus.PAUSED) return repeat.summary(res, progress.rule.period)
    return plainStatusText(res, progress, today)
}

@Suppress("CyclomaticComplexMethod") // one text per status and period
private fun plainStatusText(
    res: Resources,
    progress: RuleProgress,
    today: LocalDate,
): String? = when (progress.status) {
    RuleStatus.PAUSED -> res.getString(R.string.ui_status_paused)

    RuleStatus.NOT_ACTIVE_TODAY -> when (val period = progress.rule.period) {
        is RulePeriod.Custom -> if (today.isBefore(period.start)) {
            res.getString(R.string.ui_status_starts, shortDate(period.start, res.locale))
        } else {
            res.getString(R.string.ui_status_ended)
        }

        is RulePeriod.Once -> when {
            today.isBefore(period.start) ->
                res.getString(R.string.ui_status_starts, shortDate(period.start, res.locale))

            // CMB-02: a dated combined goal whose day passed without either part met.
            progress.rule.target is RuleTarget.Combined -> res.getString(R.string.ui_status_missed)

            else -> res.getString(R.string.ui_status_ended)
        }

        else -> res.getString(R.string.ui_status_not_today)
    }

    RuleStatus.WARNING -> res.getString(R.string.ui_status_left, formatAmount(res, progress.rule, progress.remaining))

    RuleStatus.EXCEEDED -> res.getString(
        R.string.ui_status_over_by,
        formatAmount(res, progress.rule, progress.used - progress.targetAmount),
    )

    RuleStatus.REACHED -> res.getString(
        if (progress.rule.isSingleCheck) R.string.ui_status_done else R.string.ui_status_reached,
    )

    RuleStatus.OVERDUE -> overdueText(res, progress.rule, today)

    RuleStatus.ON_TRACK -> onTrackStatusText(res, progress)
}

private fun onTrackStatusText(res: Resources, progress: RuleProgress): String? = when {
    progress.rule.type != RuleType.MIN_GOAL -> null

    progress.rule.target is RuleTarget.Combined -> res.getString(
        if (progress.hasData) R.string.ui_status_either_one else R.string.ui_status_no_data,
    )

    // A goal over several days: what it takes per day from here, so a low day can be made up later.
    // Fitness: no step in Health Connect yet is "no data", not "0 steps".
    !progress.hasData -> res.getString(R.string.ui_status_no_data)

    // CUS-01: a check box needs no numbers; a one-off names its due day instead of a daily pace.
    progress.rule.isSingleCheck -> (progress.rule.period as? RulePeriod.Once)?.due
        ?.let { res.getString(R.string.ui_status_due, shortDate(it, res.locale)) }
        ?: res.getString(R.string.ui_status_not_done)

    progress.rule.period is RulePeriod.Once -> {
        val rem = formatAmount(res, progress.rule, progress.remaining)
        val due = (progress.rule.period as RulePeriod.Once).due
        if (due != null) {
            res.getString(R.string.ui_status_to_go_due, rem, shortDate(due, res.locale))
        } else {
            res.getString(R.string.ui_status_to_go, rem)
        }
    }

    progress.daysLeft > 1 -> res.getQuantityString(
        R.plurals.ui_status_to_go_pace,
        progress.daysLeft,
        formatAmount(res, progress.rule, progress.remaining),
        formatAmount(res, progress.rule, progress.perDayToGo),
        progress.daysLeft,
    )

    else -> res.getString(R.string.ui_status_to_go, formatAmount(res, progress.rule, progress.remaining))
}

/** "Overdue since yesterday", "Overdue by 3 days". */
private fun overdueText(res: Resources, rule: UsageRule, today: LocalDate): String {
    val due = (rule.period as? RulePeriod.Once)?.due ?: return res.getString(R.string.ui_status_overdue)
    val days = ChronoUnit.DAYS.between(due, today)
    return if (days <= 1) {
        res.getString(R.string.ui_status_overdue_yesterday)
    } else {
        res.getQuantityString(R.plurals.ui_status_overdue_days, days.toInt(), days.toInt())
    }
}

private fun short(day: DayOfWeek, locale: Locale) = day.getDisplayName(TextStyle.SHORT, locale)

private const val WORKDAYS = 5
