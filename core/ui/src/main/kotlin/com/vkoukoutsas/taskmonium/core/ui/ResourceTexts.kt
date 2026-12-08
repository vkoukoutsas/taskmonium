package com.vkoukoutsas.taskmonium.core.ui

import android.annotation.SuppressLint
import android.content.res.Resources
import androidx.annotation.PluralsRes
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.Msg
import com.vkoukoutsas.taskmonium.core.model.PeriodWord
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.Texts

/**
 * I18N-01: the words built below the UI, read from `strings.xml` so they follow the app language (English, Greek).
 * [resources] is asked on every call: the app's resources follow a change of the per-app language.
 */
@Suppress("TooManyFunctions") // implements every phrase of [Texts]
class ResourceTexts(private val resources: () -> Resources) : Texts {
    private val res get() = resources()

    override fun durationNone(): String = res.getString(R.string.txt_duration_none)

    override fun durationUnderMinute(): String = res.getString(R.string.txt_duration_under_minute)

    override fun durationMinutes(minutes: Long): String = res.getString(R.string.txt_duration_minutes, minutes)

    override fun durationHoursMinutes(hours: Long, minutes: Long): String =
        res.getString(R.string.txt_duration_hours_minutes, hours, minutes)

    override fun steps(count: Long, number: String): String = plural(R.plurals.txt_steps, count, number)

    override fun sessions(count: Long, group: ActivityGroup?, number: String): String = plural(
        when (group) {
            ActivityGroup.CYCLING -> R.plurals.txt_sessions_ride
            ActivityGroup.WALKING_HIKING -> R.plurals.txt_sessions_walk
            null -> R.plurals.txt_sessions_activity
        },
        count,
        number,
    )

    override fun times(count: Long, number: String): String = plural(R.plurals.txt_times, count, number)

    override fun fitnessName(metric: RuleMetric, group: ActivityGroup?): String = res.getString(
        when {
            metric == RuleMetric.STEPS -> R.string.txt_fitness_steps
            group == ActivityGroup.CYCLING -> R.string.txt_fitness_cycling
            group == ActivityGroup.WALKING_HIKING -> R.string.txt_fitness_walking_hiking
            else -> R.string.txt_fitness_any
        },
    )

    override fun oneActivity(group: ActivityGroup?): String = res.getString(
        when (group) {
            ActivityGroup.CYCLING -> R.string.txt_one_ride
            ActivityGroup.WALKING_HIKING -> R.string.txt_one_walk
            null -> R.string.txt_one_activity
        },
    )

    override fun amountPer(word: PeriodWord): String = res.getString(
        when (word) {
            PeriodWord.DAY -> R.string.txt_per_day
            PeriodWord.WEEK -> R.string.txt_per_week
            PeriodWord.MONTH -> R.string.txt_per_month
            PeriodWord.YEAR -> R.string.txt_per_year
        },
    )

    override fun windowOf(word: PeriodWord): String = res.getString(
        when (word) {
            PeriodWord.DAY -> R.string.txt_window_day
            PeriodWord.WEEK -> R.string.txt_window_week
            PeriodWord.MONTH -> R.string.txt_window_month
            PeriodWord.YEAR -> R.string.txt_window_year
        },
    )

    override fun fromTo(start: String, end: String): String = res.getString(R.string.txt_from_to, start, end)

    override fun byDate(date: String): String = res.getString(R.string.txt_by_date, date)

    override fun onDate(date: String): String = res.getString(R.string.txt_on_date, date)

    override fun inTotal(): String = res.getString(R.string.txt_in_total)

    override fun soFar(): String = res.getString(R.string.txt_so_far)

    override fun combinedGoal(parts: List<String>, window: String): String =
        res.getString(R.string.txt_combined_goal, parts.joinToString(res.getString(R.string.txt_or_separator)), window)

    override fun amountOf(amount: String, name: String): String = res.getString(R.string.txt_amount_of, amount, name)

    override fun namedAmount(name: String, amount: String): String =
        res.getString(R.string.txt_named_amount, name, amount)

    override fun done(): String = res.getString(R.string.txt_done)

    override fun untitledGoal(): String = res.getString(R.string.txt_untitled_goal)

    override fun repeatOnDays(count: Int, window: String): String =
        res.getQuantityString(R.plurals.txt_repeat_on_days, count, count, window)

    override fun repeatInWeeks(count: Int, window: String): String =
        res.getQuantityString(R.plurals.txt_repeat_in_weeks, count, count, window)

    override fun repeatDone(done: Int, count: Int, unit: RepeatUnit): String = res.getQuantityString(
        if (unit == RepeatUnit.DAY) R.plurals.txt_repeat_days_done else R.plurals.txt_repeat_weeks_done,
        count,
        done,
        count,
    )

    override fun repeatImpossible(window: String): String = res.getString(R.string.txt_repeat_impossible, window)

    override fun repeatLeft(done: Int, count: Int, left: Int, unit: RepeatUnit): String {
        val days = unit == RepeatUnit.DAY
        val progress = res.getQuantityString(
            if (days) R.plurals.txt_repeat_days_of else R.plurals.txt_repeat_weeks_of,
            count,
            done,
            count,
        )
        val remaining = res.getQuantityString(
            if (days) R.plurals.txt_repeat_days_left else R.plurals.txt_repeat_weeks_left,
            left,
            left,
        )
        return res.getString(R.string.txt_repeat_progress, progress, remaining)
    }

    override fun monthReached(reached: Int, counted: Int): String =
        res.getString(R.string.txt_month_reached, reached, counted)

    override fun monthNothing(): String = res.getString(R.string.txt_month_nothing)

    override fun days(count: Int): String = res.getQuantityString(R.plurals.txt_n_days, count, count)

    override fun minutes(count: Long): String = plural(R.plurals.txt_n_minutes, count, count.toString())

    /** The string `msg_<name>`; the English template if it is missing (a JVM test keeps every one present). */
    override fun message(msg: Msg, vararg args: String): String {
        val id = messageId(msg)
        return if (id == 0) msg.format(*args) else res.getString(id, *args)
    }

    /** By name, so the ~60 sentences need no hand-kept table; the parity test checks each one exists. */
    @SuppressLint("DiscouragedApi")
    fun messageId(msg: Msg): Int =
        res.getIdentifier("msg_" + msg.name.lowercase(), "string", res.getResourcePackageName(R.string.txt_done))

    private fun plural(@PluralsRes id: Int, count: Long, number: String): String =
        res.getQuantityString(id, count.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), number)
}
