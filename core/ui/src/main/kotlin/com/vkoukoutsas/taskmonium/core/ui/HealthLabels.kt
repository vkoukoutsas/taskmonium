package com.vkoukoutsas.taskmonium.core.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import com.vkoukoutsas.taskmonium.core.model.HealthDataGroup
import com.vkoukoutsas.taskmonium.core.model.HealthDataType

/** HCD-12: the groups as the rationale screen and Settings name them, in the order they are shown. */
@get:StringRes
val HealthDataGroup.labelRes: Int
    get() = when (this) {
        HealthDataGroup.ACTIVITY -> R.string.ui_health_group_activity
        HealthDataGroup.BODY -> R.string.ui_health_group_body
        HealthDataGroup.VITALS -> R.string.ui_health_group_vitals
        HealthDataGroup.SLEEP -> R.string.ui_health_group_sleep
        HealthDataGroup.NUTRITION -> R.string.ui_health_group_nutrition
        HealthDataGroup.CYCLE -> R.string.ui_health_group_cycle
        HealthDataGroup.MINDFULNESS -> R.string.ui_health_group_mindfulness
    }

/** HCD-12: a data type's name, as Health Connect's own screens roughly name it. */
@get:StringRes
@Suppress("CyclomaticComplexMethod") // one name per type
val HealthDataType.labelRes: Int
    get() = when (this) {
        HealthDataType.STEPS -> R.string.ui_health_steps
        HealthDataType.EXERCISE -> R.string.ui_health_exercise
        HealthDataType.SLEEP -> R.string.ui_health_sleep
        HealthDataType.DISTANCE -> R.string.ui_health_distance
        HealthDataType.ACTIVE_CALORIES -> R.string.ui_health_active_calories
        HealthDataType.TOTAL_CALORIES -> R.string.ui_health_total_calories
        HealthDataType.FLOORS -> R.string.ui_health_floors
        HealthDataType.ELEVATION_GAINED -> R.string.ui_health_elevation
        HealthDataType.WHEELCHAIR_PUSHES -> R.string.ui_health_wheelchair_pushes
        HealthDataType.HEART_RATE -> R.string.ui_health_heart_rate
        HealthDataType.SPEED -> R.string.ui_health_speed
        HealthDataType.POWER -> R.string.ui_health_power
        HealthDataType.STEPS_CADENCE -> R.string.ui_health_step_cadence
        HealthDataType.CYCLING_CADENCE -> R.string.ui_health_cycling_cadence
        HealthDataType.HYDRATION -> R.string.ui_health_hydration
        HealthDataType.NUTRITION -> R.string.ui_health_nutrition
        HealthDataType.WEIGHT -> R.string.ui_health_weight
        HealthDataType.HEIGHT -> R.string.ui_health_height
        HealthDataType.BODY_FAT -> R.string.ui_health_body_fat
        HealthDataType.LEAN_BODY_MASS -> R.string.ui_health_lean_body_mass
        HealthDataType.BONE_MASS -> R.string.ui_health_bone_mass
        HealthDataType.BODY_WATER_MASS -> R.string.ui_health_body_water_mass
        HealthDataType.BASAL_METABOLIC_RATE -> R.string.ui_health_basal_metabolic_rate
        HealthDataType.RESTING_HEART_RATE -> R.string.ui_health_resting_heart_rate
        HealthDataType.HEART_RATE_VARIABILITY -> R.string.ui_health_hrv
        HealthDataType.BLOOD_PRESSURE -> R.string.ui_health_blood_pressure
        HealthDataType.BLOOD_GLUCOSE -> R.string.ui_health_blood_glucose
        HealthDataType.OXYGEN_SATURATION -> R.string.ui_health_oxygen_saturation
        HealthDataType.RESPIRATORY_RATE -> R.string.ui_health_respiratory_rate
        HealthDataType.BODY_TEMPERATURE -> R.string.ui_health_body_temperature
        HealthDataType.BASAL_BODY_TEMPERATURE -> R.string.ui_health_basal_body_temperature
        HealthDataType.SKIN_TEMPERATURE -> R.string.ui_health_skin_temperature
        HealthDataType.VO2_MAX -> R.string.ui_health_vo2_max
        HealthDataType.MINDFULNESS -> R.string.ui_health_mindfulness
        HealthDataType.PLANNED_EXERCISE -> R.string.ui_health_training_plans
        HealthDataType.MENSTRUATION_PERIOD -> R.string.ui_health_menstruation
        HealthDataType.MENSTRUATION_FLOW -> R.string.ui_health_menstrual_flow
        HealthDataType.INTERMENSTRUAL_BLEEDING -> R.string.ui_health_spotting
        HealthDataType.CERVICAL_MUCUS -> R.string.ui_health_cervical_mucus
        HealthDataType.OVULATION_TEST -> R.string.ui_health_ovulation_test
        HealthDataType.SEXUAL_ACTIVITY -> R.string.ui_health_sexual_activity
    }

/**
 * HCD-12: the groups of [types] with their types' names, in group order (for the rationale screen):
 * "Activity: Steps, exercise". After the first, names start lowercase, except VO2 max.
 */
fun healthGroupsText(res: Resources, types: Set<HealthDataType>): List<String> {
    val locale = res.configuration.locales[0]
    return HealthDataGroup.entries.mapNotNull { group ->
        val names = types.filter { it.group == group }.sortedBy { it.ordinal }.mapIndexed { i, type ->
            val name = res.getString(type.labelRes)
            if (i == 0 || type == HealthDataType.VO2_MAX) name else name.replaceFirstChar { it.lowercase(locale) }
        }
        names.takeIf { it.isNotEmpty() }
            ?.let { res.getString(R.string.ui_group_list, res.getString(group.labelRes), it.joinToString(", ")) }
    }
}
