package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.AchievementKind
import com.vkoukoutsas.taskmonium.core.model.AchievementScope
import com.vkoukoutsas.taskmonium.core.model.ResultSource

/** Localized [Achievement.title]: "Walk: 10 times", "10 perfect days", "7 perfect days in a row". */
internal fun achievementTitle(res: Resources, achievement: Achievement): String = when (achievement.kind) {
    AchievementKind.COMPLETIONS -> res.getString(
        R.string.goals_ach_completions,
        achievement.ruleName ?: res.getString(R.string.goals_ach_default_goal),
        timesText(res, achievement.threshold),
    )

    AchievementKind.STREAK -> res.getString(
        R.string.goals_ach_streak,
        achievement.ruleName ?: res.getString(R.string.goals_ach_default_goal),
        achievement.threshold,
    )

    AchievementKind.PERFECT_DAYS -> res.getQuantityString(
        R.plurals.goals_ach_perfect_days,
        achievement.threshold,
        achievement.threshold,
    )

    AchievementKind.PERFECT_WEEKS -> res.getQuantityString(
        R.plurals.goals_ach_perfect_weeks,
        achievement.threshold,
        achievement.threshold,
    )

    AchievementKind.PERFECT_MONTHS -> res.getQuantityString(
        R.plurals.goals_ach_perfect_months,
        achievement.threshold,
        achievement.threshold,
    )

    AchievementKind.PERFECT_RUN -> res.getString(R.string.goals_ach_perfect_run, achievement.threshold)
}

/** Localized [Achievement.scopeLabel]: area, category or group name, or null for RULE/TOTAL. */
internal fun achievementScopeLabel(res: Resources, achievement: Achievement): String? = when (achievement.scope) {
    AchievementScope.RULE, AchievementScope.TOTAL -> null
    AchievementScope.SCREEN_TIME -> res.getString(R.string.goals_area_screen_time)
    AchievementScope.FITNESS -> res.getString(R.string.goals_area_fitness)
    AchievementScope.PERSONAL -> res.getString(R.string.goals_area_personal)
    AchievementScope.COMBINED -> res.getString(R.string.goals_area_combined)
    AchievementScope.CATEGORY -> achievement.scopeName ?: res.getString(R.string.goals_ach_default_category)
    AchievementScope.GROUP -> achievement.scopeName ?: res.getString(R.string.goals_ach_default_group)
}

/** Localized [Achievement.headline]: "10 perfect days · Fitness"; "10 perfect days · All goals" for Total. */
internal fun achievementHeadline(res: Resources, achievement: Achievement): String {
    val title = achievementTitle(res, achievement)
    val scope = achievementScopeLabel(res, achievement)
    return when {
        scope != null -> res.getString(R.string.goals_ach_headline_scope, title, scope)

        achievement.scope == AchievementScope.TOTAL ->
            res.getString(R.string.goals_ach_headline_scope, title, res.getString(R.string.goals_ach_all_goals))

        else -> title
    }
}

/** Localized snackbar message for earned achievements (single headline or multi-count summary). */
internal fun celebrationMessageText(res: Resources, earned: List<Achievement>): String = when (earned.size) {
    0 -> ""

    1 -> res.getString(R.string.goals_ach_earned_one, achievementHeadline(res, earned.single()))

    else -> {
        val fromHistory = earned.all { it.source == ResultSource.BACKFILL }
        res.getQuantityString(
            if (fromHistory) R.plurals.goals_ach_earned_many_history else R.plurals.goals_ach_earned_many,
            earned.size,
            earned.size,
        )
    }
}

private fun timesText(res: Resources, n: Int): String = when (n) {
    1 -> res.getString(R.string.goals_ach_once)
    2 -> res.getString(R.string.goals_ach_twice)
    else -> res.getString(R.string.goals_ach_times, n)
}
