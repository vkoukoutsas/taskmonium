package com.vkoukoutsas.taskmonium.core.model

/** ACH-04: what an achievement is called: "Walk: 10 times", "10 perfect days", "7 perfect days in a row". */
val Achievement.title: String
    get() = when (kind) {
        AchievementKind.COMPLETIONS -> "${ruleName ?: "A goal"}: ${times(threshold)}"
        AchievementKind.STREAK -> "${ruleName ?: "A goal"}: $threshold in a row"
        AchievementKind.PERFECT_DAYS -> count(threshold, "perfect day")
        AchievementKind.PERFECT_WEEKS -> count(threshold, "perfect week")
        AchievementKind.PERFECT_MONTHS -> count(threshold, "perfect month")
        AchievementKind.PERFECT_RUN -> "$threshold perfect days in a row"
    }

/** ACH-04: which goals a perfect period covered: an area, a category or group name, or null for one goal and all. */
val Achievement.scopeLabel: String?
    get() = when (scope) {
        AchievementScope.RULE, AchievementScope.TOTAL -> null
        AchievementScope.SCREEN_TIME -> "Screen time"
        AchievementScope.FITNESS -> "Fitness"
        AchievementScope.PERSONAL -> "Personal"
        AchievementScope.COMBINED -> "Combined"
        AchievementScope.CATEGORY -> scopeName ?: "A category"
        AchievementScope.GROUP -> scopeName ?: "A group"
    }

/** "10 perfect days · Fitness"; "10 perfect days · All goals" for Total. */
val Achievement.headline: String
    get() = when {
        scopeLabel != null -> "$title · $scopeLabel"
        scope == AchievementScope.TOTAL -> "$title · All goals"
        else -> title
    }

/** ACH-04 (A7): one notification or snackbar for what was earned together. */
data class Celebration(val title: String, val text: String)

object Celebrations {
    private const val NAMED = 3

    /** One achievement: its headline; several: how many, naming the first few; null for none. */
    fun of(earned: List<Achievement>): Celebration? = when (earned.size) {
        0 -> null
        1 -> Celebration("Achievement earned", earned.single().headline)
        else -> summary(earned)
    }

    private fun summary(earned: List<Achievement>): Celebration {
        val fromHistory = earned.all { it.source == ResultSource.BACKFILL }
        val title = "You earned ${earned.size} achievements" + if (fromHistory) " from your history" else ""
        val best = earned.sortedByDescending { it.threshold }.take(NAMED).map { it.headline }
        val more = earned.size - best.size
        return Celebration(title, best.joinToString(", ") + if (more > 0) " and $more more" else "")
    }
}

private fun times(n: Int): String = when (n) {
    1 -> "once"
    2 -> "twice"
    else -> "$n times"
}

private fun count(n: Int, noun: String): String = if (n == 1) "1 $noun" else "$n ${noun}s"
