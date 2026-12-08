package com.vkoukoutsas.taskmonium.core.model

/** The calendar word a goal's amount or window is for. */
enum class PeriodWord { DAY, WEEK, MONTH, YEAR }

/**
 * I18N-01: the words that are built below the UI (durations, amounts, goal phrases, notification texts), which cannot
 * read Android resources themselves. [EnglishTexts] is the default (and what JVM tests see); the app installs a
 * resource-backed implementation with [TextsHolder.install], so English and Greek come from `strings.xml`.
 * Numbers and dates arrive already formatted for the locale; an implementation only places them in a phrase.
 */
@Suppress("TooManyFunctions") // one method per phrase; a smaller interface would only move the phrases around
interface Texts {
    // ---- Durations and amounts ----

    /** "0m". */
    fun durationNone(): String

    /** "<1m". */
    fun durationUnderMinute(): String

    /** "45m". */
    fun durationMinutes(minutes: Long): String

    /** "2h 05m". */
    fun durationHoursMinutes(hours: Long, minutes: Long): String

    /** "1 step", "8,412 steps" ([count] picks the form, [number] is formatted). */
    fun steps(count: Long, number: String): String

    /** "1 ride", "3 walks", "2 activities". */
    fun sessions(count: Long, group: ActivityGroup?, number: String): String

    /** "1 time", "3 times": a done / not done goal. */
    fun times(count: Long, number: String): String

    /** "Steps" or the activity group's name; [group] null = "Any activity". */
    fun fitnessName(metric: RuleMetric, group: ActivityGroup?): String

    /** "a ride", "a walk", "an activity". */
    fun oneActivity(group: ActivityGroup?): String

    // ---- Goal phrases ----

    /** "a day", "a week", "a month", "a year". */
    fun amountPer(word: PeriodWord): String

    /** "today", "this week", "this month", "this year". */
    fun windowOf(word: PeriodWord): String

    /** "from 1 Dec to 14 Dec". */
    fun fromTo(start: String, end: String): String

    /** "by 14 Dec". */
    fun byDate(date: String): String

    /** "on 9 Dec". */
    fun onDate(date: String): String

    /** "in total". */
    fun inTotal(): String

    /** "so far". */
    fun soFar(): String

    /** "5,000 steps or a ride today": the [parts] joined with "or", then the window. */
    fun combinedGoal(parts: List<String>, window: String): String

    /** "30m of German": an amount of time in a named target. */
    fun amountOf(amount: String, name: String): String

    /** "Water: 8 glasses". */
    fun namedAmount(name: String, amount: String): String

    /** "Done" (a quick log of a done / not done goal). */
    fun done(): String

    /** "Untitled goal". */
    fun untitledGoal(): String

    // ---- Repeat-count goals (CMB-07) ----

    /** "on 5 days a week": [window] is "a week", "a month", ... */
    fun repeatOnDays(count: Int, window: String): String

    /** "in 3 weeks a month". */
    fun repeatInWeeks(count: Int, window: String): String

    /** "Done: 5 of 5 days". */
    fun repeatDone(done: Int, count: Int, unit: RepeatUnit): String

    /** "No longer possible this week". */
    fun repeatImpossible(window: String): String

    /** "3 of 5 days · 4 days left". */
    fun repeatLeft(done: Int, count: Int, left: Int, unit: RepeatUnit): String

    // ---- Month calendar ----

    /** "12 of 20 days reached". */
    fun monthReached(reached: Int, counted: Int): String

    /** "Nothing counted this month". */
    fun monthNothing(): String

    // ---- Notifications ----

    /** "1 day", "4 days". */
    fun days(count: Int): String

    /** "1 minute", "40 minutes". */
    fun minutes(count: Long): String

    /** A notification sentence ([Msg]) with its arguments put in. */
    fun message(msg: Msg, vararg args: String): String
}

/** Shorthand for `TextsHolder.current.message(...)`. */
fun Msg.text(vararg args: String): String = TextsHolder.current.message(this, *args)

/** The process-wide [Texts]: English until the app installs the resource-backed one at start. */
object TextsHolder {
    @Volatile
    var current: Texts = EnglishTexts
        private set

    fun install(texts: Texts) {
        current = texts
    }

    /** For tests: back to English. */
    fun reset() {
        current = EnglishTexts
    }
}

/** English, with no Android in it: the default and what the JVM tests of the text helpers assert. */
@Suppress("TooManyFunctions") // implements every phrase of [Texts]
object EnglishTexts : Texts {
    override fun durationNone() = "0m"

    override fun durationUnderMinute() = "<1m"

    override fun durationMinutes(minutes: Long) = "${minutes}m"

    override fun durationHoursMinutes(hours: Long, minutes: Long) = "${hours}h %02dm".format(minutes)

    override fun steps(count: Long, number: String) = "$number ${if (count == 1L) "step" else "steps"}"

    override fun sessions(count: Long, group: ActivityGroup?, number: String): String {
        val (one, many) = when (group) {
            ActivityGroup.CYCLING -> "ride" to "rides"
            ActivityGroup.WALKING_HIKING -> "walk" to "walks"
            null -> "activity" to "activities"
        }
        return "$number ${if (count == 1L) one else many}"
    }

    override fun times(count: Long, number: String) = "$number ${if (count == 1L) "time" else "times"}"

    override fun fitnessName(metric: RuleMetric, group: ActivityGroup?) = when {
        metric == RuleMetric.STEPS -> "Steps"
        group == ActivityGroup.CYCLING -> "Cycling"
        group == ActivityGroup.WALKING_HIKING -> "Walking & hiking"
        else -> "Any activity"
    }

    override fun oneActivity(group: ActivityGroup?) = when (group) {
        ActivityGroup.CYCLING -> "a ride"
        ActivityGroup.WALKING_HIKING -> "a walk"
        null -> "an activity"
    }

    override fun amountPer(word: PeriodWord) = when (word) {
        PeriodWord.DAY -> "a day"
        PeriodWord.WEEK -> "a week"
        PeriodWord.MONTH -> "a month"
        PeriodWord.YEAR -> "a year"
    }

    override fun windowOf(word: PeriodWord) = when (word) {
        PeriodWord.DAY -> "today"
        PeriodWord.WEEK -> "this week"
        PeriodWord.MONTH -> "this month"
        PeriodWord.YEAR -> "this year"
    }

    override fun fromTo(start: String, end: String) = "from $start to $end"

    override fun byDate(date: String) = "by $date"

    override fun onDate(date: String) = "on $date"

    override fun inTotal() = "in total"

    override fun soFar() = "so far"

    override fun combinedGoal(parts: List<String>, window: String) = "${parts.joinToString(" or ")} $window"

    override fun amountOf(amount: String, name: String) = "$amount of $name"

    override fun namedAmount(name: String, amount: String) = "$name: $amount"

    override fun done() = "Done"

    override fun untitledGoal() = "Untitled goal"

    override fun repeatOnDays(count: Int, window: String) = "on $count ${if (count == 1) "day" else "days"} $window"

    override fun repeatInWeeks(count: Int, window: String) = "in $count ${if (count == 1) "week" else "weeks"} $window"

    override fun repeatDone(done: Int, count: Int, unit: RepeatUnit) = "Done: $done of $count ${plural(unit, count)}"

    override fun repeatImpossible(window: String) = "No longer possible $window"

    override fun repeatLeft(done: Int, count: Int, left: Int, unit: RepeatUnit) =
        "$done of $count ${plural(unit, count)} · $left ${plural(unit, left)} left"

    override fun monthReached(reached: Int, counted: Int) = "$reached of $counted days reached"

    override fun monthNothing() = "Nothing counted this month"

    override fun days(count: Int) = "$count ${if (count == 1) "day" else "days"}"

    override fun minutes(count: Long) = "$count ${if (count == 1L) "minute" else "minutes"}"

    override fun message(msg: Msg, vararg args: String) = msg.format(*args)

    private fun plural(unit: RepeatUnit, count: Int): String = when (unit) {
        RepeatUnit.DAY -> if (count == 1) "day" else "days"
        RepeatUnit.WEEK -> if (count == 1) "week" else "weeks"
    }
}
