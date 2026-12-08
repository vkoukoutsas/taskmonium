package com.vkoukoutsas.taskmonium.core.model

/**
 * ACH-04: what an achievement is called: "Walk: 10 times", "10 perfect days", "7 perfect days in a row". I18N-01: the
 * words come from [Msg], so the notification follows the app language.
 */
val Achievement.title: String
    get() {
        val goal = ruleName ?: Msg.ACH_A_GOAL.text()
        return when (kind) {
            AchievementKind.COMPLETIONS -> when (threshold) {
                1 -> Msg.ACH_ONCE.text(goal)
                2 -> Msg.ACH_TWICE.text(goal)
                else -> Msg.ACH_TIMES.text(goal, "$threshold")
            }

            AchievementKind.STREAK -> Msg.ACH_STREAK.text(goal, "$threshold")

            AchievementKind.PERFECT_DAYS -> count(threshold, Msg.ACH_PERFECT_DAY, Msg.ACH_PERFECT_DAYS)

            AchievementKind.PERFECT_WEEKS -> count(threshold, Msg.ACH_PERFECT_WEEK, Msg.ACH_PERFECT_WEEKS)

            AchievementKind.PERFECT_MONTHS -> count(threshold, Msg.ACH_PERFECT_MONTH, Msg.ACH_PERFECT_MONTHS)

            AchievementKind.PERFECT_RUN -> Msg.ACH_PERFECT_RUN.text("$threshold")
        }
    }

/** ACH-04: which goals a perfect period covered: an area, a category or group name, or null for one goal and all. */
val Achievement.scopeLabel: String?
    get() = when (scope) {
        AchievementScope.RULE, AchievementScope.TOTAL -> null
        AchievementScope.SCREEN_TIME -> Msg.ACH_SCOPE_SCREEN_TIME.text()
        AchievementScope.FITNESS -> Msg.ACH_SCOPE_FITNESS.text()
        AchievementScope.PERSONAL -> Msg.ACH_SCOPE_PERSONAL.text()
        AchievementScope.COMBINED -> Msg.ACH_SCOPE_COMBINED.text()
        AchievementScope.CATEGORY -> scopeName ?: Msg.ACH_A_CATEGORY.text()
        AchievementScope.GROUP -> scopeName ?: Msg.ACH_A_GROUP.text()
    }

/** "10 perfect days · Fitness"; "10 perfect days · All goals" for Total. */
val Achievement.headline: String
    get() {
        val label = scopeLabel ?: Msg.ACH_ALL_GOALS.text().takeIf { scope == AchievementScope.TOTAL }
        return if (label != null) Msg.ACH_HEADLINE.text(title, label) else title
    }

/** ACH-04 (A7): one notification or snackbar for what was earned together. */
data class Celebration(val title: String, val text: String)

object Celebrations {
    private const val NAMED = 3

    /** One achievement: its headline; several: how many, naming the first few; null for none. */
    fun of(earned: List<Achievement>): Celebration? = when (earned.size) {
        0 -> null
        1 -> Celebration(Msg.ACH_EARNED.text(), earned.single().headline)
        else -> summary(earned)
    }

    private fun summary(earned: List<Achievement>): Celebration {
        val fromHistory = earned.all { it.source == ResultSource.BACKFILL }
        val title = (if (fromHistory) Msg.ACH_EARNED_MANY_HISTORY else Msg.ACH_EARNED_MANY).text("${earned.size}")
        val best = earned.sortedByDescending { it.threshold }.take(NAMED).joinToString(", ") { it.headline }
        val more = earned.size - NAMED
        return Celebration(title, if (more > 0) Msg.ACH_AND_MORE.text(best, "$more") else best)
    }
}

private fun count(n: Int, one: Msg, many: Msg): String = if (n == 1) one.text() else many.text("$n")
