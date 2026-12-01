package com.vkoukoutsas.taskmonium.feature.goals

import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain

/**
 * UX-32: examples on the empty Goals screen, across all areas, so a new user sees what can be tracked. Each opens the
 * editor prefilled; nothing is saved until Save. The names travel in the editor route: rename with care.
 */
@Suppress("MagicNumber") // the example amounts themselves
enum class GoalTemplate(val label: String, val domain: TrackingDomain, val form: RuleForm) {
    SCREEN_TIME_CAP(
        "Screen time under 3 h a day",
        TrackingDomain.SCREEN_TIME,
        RuleForm(RuleTarget.TotalScreenTime, RuleType.LIMIT, amount = 180),
    ),
    STEPS("8,000 steps a day", TrackingDomain.FITNESS, RuleForm.NEW_FITNESS),
    RIDES(
        "3 rides a week",
        TrackingDomain.FITNESS,
        RuleForm(
            RuleTarget.Fitness(RuleMetric.ACTIVITY_SESSIONS, ActivityGroup.CYCLING),
            RuleType.MIN_GOAL,
            amount = 3,
            period = RulePeriod.Weekly,
        ),
    ),
    VITAMINS(
        "Take vitamins daily",
        TrackingDomain.CUSTOM,
        RuleForm(RuleTarget.Custom(icon = "💊"), RuleType.MIN_GOAL, amount = 1, name = "Take vitamins"),
    ),
    WATER(
        "8 glasses of water a day",
        TrackingDomain.CUSTOM,
        RuleForm(
            RuleTarget.Custom(CustomKind.AMOUNT, unit = "glasses", icon = "💧"),
            RuleType.MIN_GOAL,
            amount = 8,
            name = "Drink water",
        ),
    ),
    READING(
        "Read 20 pages a day",
        TrackingDomain.CUSTOM,
        RuleForm(
            RuleTarget.Custom(CustomKind.AMOUNT, unit = "pages", step = 5, icon = "📖"),
            RuleType.MIN_GOAL,
            amount = 20,
            name = "Read",
        ),
    ),
    ;

    companion object {
        /** The examples for the areas shown, the current one first. */
        fun shownFor(current: TrackingDomain, domains: List<TrackingDomain>): List<GoalTemplate> =
            entries.filter { it.domain in domains }.sortedBy { if (it.domain == current) 0 else 1 }

        fun named(name: String?): GoalTemplate? = entries.firstOrNull { it.name == name }
    }
}
