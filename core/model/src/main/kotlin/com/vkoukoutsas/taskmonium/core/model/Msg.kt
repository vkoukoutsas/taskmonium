package com.vkoukoutsas.taskmonium.core.model

/**
 * I18N-01: the sentences of the phone notifications, built below the UI. [english] is the template (the default and what
 * the JVM tests see); `{0}`, `{1}`, ... are the arguments, which arrive already formatted for the locale. The
 * resource-backed [Texts] reads the string `msg_<lowercase name>` of `strings.xml` (`%1$s`, `%2$s`, ...), so every entry
 * needs one in English and in Greek (a JVM test checks that).
 */
@Suppress("MaxLineLength") // the English templates read best on one line each
enum class Msg(val english: String) {
    // ---- Limits ----
    LIMIT_REACHED_TITLE("Limit reached: {0}"),
    LIMIT_REACHED_TEXT("{0} used {1}. Your limit is {2}."),
    LIMIT_WARNING_TITLE("{0}: {1} of {2} {3}"),
    LIMIT_WARNING_TEXT("{0} left before your limit."),

    // ---- Goal reminders (screen time) ----
    TIME_FOR("Time for {0}"),
    NOT_STARTED_DAILY("You haven't started {0} today. Your goal is {1}. {2}"),
    NOT_STARTED_PERIOD("No {0} yet {1}. Goal: {2}, {3}. {4}"),
    IN_PROGRESS_DAILY_TITLE("{0}: {1} of {2}"),
    IN_PROGRESS_DAILY_TEXT("Only {0} left to reach today's goal. {1}"),
    IN_PROGRESS_PERIOD_TITLE("{0} {1}: {2} of {3}"),
    IN_PROGRESS_PERIOD_TEXT("Only {0} left, {1}. {2}"),
    PACE_DAYS("about {0} a day for {1}"),
    PACE_LAST_DAY("and today is the last day"),
    DAYS_LEFT("{0} left"),
    LAST_DAY("today is the last day"),

    // ---- Motivation (screen-time goals not started, and any goal under way) ----
    NOT_STARTED_1("A few minutes now make it easier later."),
    NOT_STARTED_2("Start small: ten minutes count."),
    NOT_STARTED_3("Today is a good day to begin."),
    NOT_STARTED_4("The first minutes are the hardest. Go!"),
    IN_PROGRESS_1("You've got this!"),
    IN_PROGRESS_2("Nice progress, keep going."),
    IN_PROGRESS_3("You're well on your way."),
    IN_PROGRESS_4("A little more and it's done."),

    // ---- Custom goals ----
    CUSTOM_DUE_TODAY("It's due today."),
    CUSTOM_DUE_TOMORROW("It's due tomorrow."),
    CUSTOM_DUE_ON("Due {0}."),
    CUSTOM_GOAL("Goal: {0} {1}."),
    CUSTOM_TO_GO("{0} to go {1}."),
    CUSTOM_NOT_DONE("Not done {0} yet."),
    CUSTOM_LOGGED_DONE("Done. Nice work!"),
    CUSTOM_LOGGED_REACHED("Logged. Goal reached: {0}."),
    CUSTOM_LOGGED("Logged. {0}."),
    CUSTOM_OVERDUE_TITLE("{0} is overdue"),
    CUSTOM_OVERDUE_DUE("It was due {0}. Still to do: {1}."),
    CUSTOM_OVERDUE("Still to do: {0}."),

    // ---- Combined goals ----
    COMBINED_SO_FAR("So far {0} of {1}."),
    COMBINED_EITHER("Either one does it."),

    // ---- Fitness goals ----
    GOAL_REACHED_TITLE("Goal reached: {0}"),
    FIT_REACHED_STEPS("{0} {1}. Nice walk!"),
    GOAL_REACHED_TEXT("{0} {1}. Well done!"),
    FIT_TIME_FOR_WALK("Time for a walk"),
    FIT_TIME_FOR_RIDE("Time for a ride"),
    FIT_TIME_TO_MOVE("Time to move"),
    FIT_STEPS_NO_DATA("No steps in Health Connect yet {0}. Your goal is {1}."),
    FIT_STEPS_LOW("Only {0} so far {1}. Your goal is {2}. {3}"),
    FIT_STEPS_DAILY_TITLE("Steps: {0} of {1}"),
    FIT_STEPS_DAILY_TEXT("{0} to go, about {1} of walking. {2}"),
    FIT_STEPS_PERIOD_TITLE("Steps {0}: {1} of {2}"),
    FIT_STEPS_PERIOD_TEXT("{0} to go, {1}. {2}"),
    FIT_NOTHING_WALK("walk or hike"),
    FIT_NOTHING_RIDE("ride"),
    FIT_NOTHING_ANY("walk, hike or ride"),
    FIT_NONE_DAILY("No {0} in Health Connect yet {1}. Your goal is {2}."),
    FIT_NONE_PERIOD("No {0} in Health Connect yet {1}. Your goal is {2}, {3}."),
    FIT_SESSIONS_NONE("No {0} in Health Connect yet {1}. Goal: {2}, {3}."),
    FIT_SESSIONS_TITLE("{0}: {1} {2}"),
    FIT_ONE_MORE("One more {0} to go, {1}. {2}"),
    FIT_SESSIONS_TO_GO("{0} to go, {1}. {2}"),

    // ---- Achievements (ACH-04) ----
    ACH_A_GOAL("A goal"),
    ACH_ONCE("{0}: once"),
    ACH_TWICE("{0}: twice"),
    ACH_TIMES("{0}: {1} times"),
    ACH_STREAK("{0}: {1} in a row"),
    ACH_PERFECT_DAY("1 perfect day"),
    ACH_PERFECT_DAYS("{0} perfect days"),
    ACH_PERFECT_WEEK("1 perfect week"),
    ACH_PERFECT_WEEKS("{0} perfect weeks"),
    ACH_PERFECT_MONTH("1 perfect month"),
    ACH_PERFECT_MONTHS("{0} perfect months"),
    ACH_PERFECT_RUN("{0} perfect days in a row"),
    ACH_SCOPE_SCREEN_TIME("Screen time"),
    ACH_SCOPE_FITNESS("Fitness"),
    ACH_SCOPE_PERSONAL("Personal"),
    ACH_SCOPE_COMBINED("Combined"),
    ACH_A_CATEGORY("A category"),
    ACH_A_GROUP("A group"),
    ACH_ALL_GOALS("All goals"),
    ACH_HEADLINE("{0} · {1}"),
    ACH_EARNED("Achievement earned"),
    ACH_EARNED_MANY("You earned {0} achievements"),
    ACH_EARNED_MANY_HISTORY("You earned {0} achievements from your history"),
    ACH_AND_MORE("{0} and {1} more"),
    ;

    /** [english] with the arguments put in (in one pass, so an argument that contains "{1}" stays as it is). */
    fun format(vararg args: String): String = PLACEHOLDER.replace(english) { match ->
        args.getOrNull(match.groupValues[1].toInt()) ?: match.value
    }

    companion object {
        /** `{0}`, `{1}`, ... */
        val PLACEHOLDER = Regex("""\{(\d)}""")

        /** The motivation lines for a goal not started yet. */
        val notStarted: List<Msg> = listOf(NOT_STARTED_1, NOT_STARTED_2, NOT_STARTED_3, NOT_STARTED_4)

        /** The motivation lines for a goal under way. */
        val inProgress: List<Msg> = listOf(IN_PROGRESS_1, IN_PROGRESS_2, IN_PROGRESS_3, IN_PROGRESS_4)
    }
}
