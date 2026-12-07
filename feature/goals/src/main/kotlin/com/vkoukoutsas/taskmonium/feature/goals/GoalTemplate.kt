package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import androidx.annotation.StringRes
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain

/**
 * UX-32 / UX-10 A: examples on the empty Goals screen and in the "Add" sheet, across all areas. Each opens the
 * editor prefilled; nothing is saved until Save. The names travel in the editor route: rename with care.
 */
@Suppress("MagicNumber") // the example amounts themselves
enum class GoalTemplate(
    @param:StringRes val labelRes: Int,
    val domain: TrackingDomain,
    private val baseForm: RuleForm,
    @param:StringRes private val nameRes: Int? = null,
    @param:StringRes private val unitRes: Int? = null,
) {
    SCREEN_TIME_CAP(
        R.string.goals_template_screen_time,
        TrackingDomain.SCREEN_TIME,
        RuleForm(RuleTarget.TotalScreenTime, RuleType.LIMIT, amount = 180),
    ),
    STEPS(R.string.goals_template_steps, TrackingDomain.FITNESS, RuleForm.NEW_FITNESS),
    RIDES(
        R.string.goals_template_rides,
        TrackingDomain.FITNESS,
        RuleForm(
            RuleTarget.Fitness(RuleMetric.ACTIVITY_SESSIONS, ActivityGroup.CYCLING),
            RuleType.MIN_GOAL,
            amount = 3,
            period = RulePeriod.Weekly,
        ),
    ),
    VITAMINS(
        R.string.goals_template_vitamins,
        TrackingDomain.CUSTOM,
        RuleForm(RuleTarget.Custom(icon = "💊"), RuleType.MIN_GOAL, amount = 1),
        nameRes = R.string.goals_template_vitamins_name,
    ),
    WATER(
        R.string.goals_template_water,
        TrackingDomain.CUSTOM,
        RuleForm(
            RuleTarget.Custom(CustomKind.AMOUNT, icon = "💧"),
            RuleType.MIN_GOAL,
            amount = 8,
        ),
        nameRes = R.string.goals_template_water_name,
        unitRes = R.string.goals_template_water_unit,
    ),
    READING(
        R.string.goals_template_reading,
        TrackingDomain.CUSTOM,
        RuleForm(
            RuleTarget.Custom(CustomKind.AMOUNT, step = 5, icon = "📖"),
            RuleType.MIN_GOAL,
            amount = 20,
        ),
        nameRes = R.string.goals_template_reading_name,
        unitRes = R.string.goals_template_reading_unit,
    ),
    ;

    fun form(res: Resources): RuleForm {
        val localizedName = nameRes?.let(res::getString) ?: baseForm.name
        val localizedUnit = unitRes?.let(res::getString) ?: baseForm.custom?.unit
        val target = baseForm.custom?.copy(unit = localizedUnit) ?: baseForm.target
        return baseForm.copy(name = localizedName, target = target)
    }

    companion object {
        /** The examples for the areas shown (Fitness only when turned on), in area order. */
        fun shownFor(domains: List<TrackingDomain>): List<GoalTemplate> = entries.filter { it.domain in domains }

        fun named(name: String?): GoalTemplate? = entries.firstOrNull { it.name == name }
    }
}
