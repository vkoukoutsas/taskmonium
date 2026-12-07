package com.vkoukoutsas.taskmonium.core.model

import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Platform-free text pieces shared by the UI (core:ui) and notifications (GOAL-06). Words come from [TextsHolder]. */
object Durations {
    /** "2h 05m", "45m", "<1m". Compact, fixed style used everywhere a duration is shown; units follow the language. */
    fun format(millis: Long): String {
        val texts = TextsHolder.current
        val totalMinutes = millis / MINUTE_MS
        val hours = totalMinutes / MINUTES_PER_HOUR
        val minutes = totalMinutes % MINUTES_PER_HOUR
        return when {
            millis <= 0 -> texts.durationNone()
            totalMinutes == 0L -> texts.durationUnderMinute()
            hours == 0L -> texts.durationMinutes(minutes)
            else -> texts.durationHoursMinutes(hours, minutes)
        }
    }

    private const val MINUTE_MS = 60_000L
    private const val MINUTES_PER_HOUR = 60
}

/** Amounts of any rule metric (FIT-12): "1h 05m", "8,412 steps", "3 rides". */
object Amounts {
    /** [value] in the metric's base unit: milliseconds for time, otherwise a count. */
    fun format(metric: RuleMetric, value: Long, group: ActivityGroup? = null, locale: Locale = Locale.getDefault()) =
        when (metric) {
            RuleMetric.SCREEN_TIME, RuleMetric.ACTIVITY_MINUTES -> Durations.format(value)
            RuleMetric.STEPS -> steps(value, locale)
            RuleMetric.ACTIVITY_SESSIONS -> sessions(value, group, locale)
            RuleMetric.CUSTOM_COUNT -> number(value, locale)
            RuleMetric.COMBINED -> "${number(value, locale)} %"
        }

    /** CUS-01: "1 time", "3 times" (done / not done), "8 glasses", "12" (an amount without a unit). */
    fun custom(value: Long, target: RuleTarget.Custom, locale: Locale = Locale.getDefault()): String =
        if (target.kind == CustomKind.CHECK) {
            TextsHolder.current.times(value, number(value, locale))
        } else {
            listOfNotNull(number(value, locale), target.unit?.trim()?.takeIf { it.isNotEmpty() }).joinToString(" ")
        }

    fun steps(value: Long, locale: Locale = Locale.getDefault()): String =
        TextsHolder.current.steps(value, number(value, locale))

    /** "1 ride", "3 walks", "2 activities". */
    fun sessions(value: Long, group: ActivityGroup?, locale: Locale = Locale.getDefault()): String =
        TextsHolder.current.sessions(value, group, number(value, locale))

    /** "8,412" with the locale's grouping. */
    fun number(value: Long, locale: Locale = Locale.getDefault()): String =
        NumberFormat.getIntegerInstance(locale).format(value)
}

/** [value] in this rule's unit: "45m", "8,412 steps", "2 rides". */
fun UsageRule.formatAmount(value: Long, locale: Locale = Locale.getDefault()): String = when (val t = target) {
    is RuleTarget.Custom -> Amounts.custom(value, t, locale)
    else -> Amounts.format(metric, value, (t as? RuleTarget.Fitness)?.group, locale)
}

/** "Steps", "Walking & hiking", "Cycling", "Any activity": how a fitness target is named. */
val RuleTarget.Fitness.displayName: String
    get() = TextsHolder.current.fitnessName(metric, group)

/** The calendar word of a plain period; null for dated ones. */
private val RulePeriod.word: PeriodWord?
    get() = when (this) {
        RulePeriod.Daily -> PeriodWord.DAY
        RulePeriod.Weekly -> PeriodWord.WEEK
        RulePeriod.Monthly -> PeriodWord.MONTH
        RulePeriod.Yearly -> PeriodWord.YEAR
        is RulePeriod.Custom, is RulePeriod.Once -> null
    }

/** "a day", "a week", "a month", "from 1 Dec to 14 Dec": what the amount is for. */
fun RulePeriod.amountSuffix(locale: Locale = Locale.getDefault()): String {
    val texts = TextsHolder.current
    return when (this) {
        is RulePeriod.Custom -> texts.fromTo(shortDate(start, locale), shortDate(end, locale))
        is RulePeriod.Once -> due?.let { texts.byDate(shortDate(it, locale)) } ?: texts.inTotal()
        else -> texts.amountPer(requireNotNull(word))
    }
}

/** "today", "this week", "this month", "by 14 Dec", "so far": the window a progress line talks about. */
fun RulePeriod.windowPhrase(locale: Locale = Locale.getDefault()): String {
    val texts = TextsHolder.current
    return when (this) {
        is RulePeriod.Custom -> texts.byDate(shortDate(end, locale))
        is RulePeriod.Once -> due?.let { texts.byDate(shortDate(it, locale)) } ?: texts.soFar()
        else -> texts.windowOf(requireNotNull(word))
    }
}

/** "1 Dec": day and short month in [locale]. */
fun shortDate(date: LocalDate, locale: Locale = Locale.getDefault()): String =
    date.format(DateTimeFormatter.ofPattern("d MMM", locale))

/** CMB-07: "on 5 days a week", "in 3 weeks a month": how often a repeat-count goal must be met. */
fun RuleRepeat.phrase(period: RulePeriod): String {
    val texts = TextsHolder.current
    val window = period.amountSuffix()
    return when (unit) {
        RepeatUnit.DAY -> texts.repeatOnDays(count, window)
        RepeatUnit.WEEK -> texts.repeatInWeeks(count, window)
    }
}

/** CMB-07: "3 of 5 days · 4 days left", "No longer possible this week", "Done: 5 of 5 days". */
fun RepeatProgress.summary(period: RulePeriod): String {
    val texts = TextsHolder.current
    return when {
        isMet -> texts.repeatDone(done, count, unit)
        !isPossible -> texts.repeatImpossible(period.windowPhrase())
        else -> texts.repeatLeft(done, count, left, unit)
    }
}
