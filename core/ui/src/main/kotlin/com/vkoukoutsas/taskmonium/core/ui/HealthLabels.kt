package com.vkoukoutsas.taskmonium.core.ui

import com.vkoukoutsas.taskmonium.core.model.HealthDataGroup
import com.vkoukoutsas.taskmonium.core.model.HealthDataType

/** HCD-12: the groups as the rationale screen and Settings name them, in the order they are shown. */
val HealthDataGroup.label: String
    get() = when (this) {
        HealthDataGroup.ACTIVITY -> "Activity"
        HealthDataGroup.BODY -> "Body measurements"
        HealthDataGroup.VITALS -> "Vitals"
        HealthDataGroup.SLEEP -> "Sleep"
        HealthDataGroup.NUTRITION -> "Nutrition"
        HealthDataGroup.CYCLE -> "Cycle tracking"
        HealthDataGroup.MINDFULNESS -> "Mindfulness"
    }

/** HCD-12: a data type's name, as Health Connect's own screens roughly name it. */
@Suppress("CyclomaticComplexMethod") // one name per type
val HealthDataType.label: String
    get() = when (this) {
        HealthDataType.STEPS -> "Steps"
        HealthDataType.EXERCISE -> "Exercise"
        HealthDataType.SLEEP -> "Sleep"
        HealthDataType.DISTANCE -> "Distance"
        HealthDataType.ACTIVE_CALORIES -> "Active calories"
        HealthDataType.TOTAL_CALORIES -> "Total calories"
        HealthDataType.FLOORS -> "Floors climbed"
        HealthDataType.ELEVATION_GAINED -> "Elevation gained"
        HealthDataType.WHEELCHAIR_PUSHES -> "Wheelchair pushes"
        HealthDataType.HEART_RATE -> "Heart rate"
        HealthDataType.SPEED -> "Speed"
        HealthDataType.POWER -> "Power"
        HealthDataType.STEPS_CADENCE -> "Step cadence"
        HealthDataType.CYCLING_CADENCE -> "Cycling cadence"
        HealthDataType.HYDRATION -> "Hydration"
        HealthDataType.NUTRITION -> "Nutrition"
        HealthDataType.WEIGHT -> "Weight"
        HealthDataType.HEIGHT -> "Height"
        HealthDataType.BODY_FAT -> "Body fat"
        HealthDataType.LEAN_BODY_MASS -> "Lean body mass"
        HealthDataType.BONE_MASS -> "Bone mass"
        HealthDataType.BODY_WATER_MASS -> "Body water mass"
        HealthDataType.BASAL_METABOLIC_RATE -> "Basal metabolic rate"
        HealthDataType.RESTING_HEART_RATE -> "Resting heart rate"
        HealthDataType.HEART_RATE_VARIABILITY -> "Heart rate variability"
        HealthDataType.BLOOD_PRESSURE -> "Blood pressure"
        HealthDataType.BLOOD_GLUCOSE -> "Blood glucose"
        HealthDataType.OXYGEN_SATURATION -> "Oxygen saturation"
        HealthDataType.RESPIRATORY_RATE -> "Respiratory rate"
        HealthDataType.BODY_TEMPERATURE -> "Body temperature"
        HealthDataType.BASAL_BODY_TEMPERATURE -> "Basal body temperature"
        HealthDataType.SKIN_TEMPERATURE -> "Skin temperature"
        HealthDataType.VO2_MAX -> "VO2 max"
        HealthDataType.MINDFULNESS -> "Mindfulness"
        HealthDataType.PLANNED_EXERCISE -> "Training plans"
        HealthDataType.MENSTRUATION_PERIOD -> "Menstruation"
        HealthDataType.MENSTRUATION_FLOW -> "Menstrual flow"
        HealthDataType.INTERMENSTRUAL_BLEEDING -> "Spotting"
        HealthDataType.CERVICAL_MUCUS -> "Cervical mucus"
        HealthDataType.OVULATION_TEST -> "Ovulation test"
        HealthDataType.SEXUAL_ACTIVITY -> "Sexual activity"
    }

/** HCD-12: the groups of [types] with their types' names, in group order (for the rationale screen). */
fun healthGroupsText(types: Set<HealthDataType>): List<String> = HealthDataGroup.entries.mapNotNull { group ->
    val names = types.filter { it.group == group }.sortedBy { it.ordinal }.map { it.label }
    if (names.isEmpty()) null else "${group.label}: ${names.joinToString(", ").lowercaseAfterFirst()}"
}

private fun String.lowercaseAfterFirst(): String =
    split(", ").mapIndexed { i, s -> if (i == 0 || s.startsWith("VO2")) s else s.replaceFirstChar(Char::lowercase) }
        .joinToString(", ")
