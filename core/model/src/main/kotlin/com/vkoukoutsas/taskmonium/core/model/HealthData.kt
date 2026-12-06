package com.vkoukoutsas.taskmonium.core.model

/** How a Health Connect type is stored (docs/DB_MIGRATION_PLAN.md, shapes A–E). */
enum class HealthStorage {
    /** Hourly aggregates in `fitness_hourly` (Health Connect removes the overlap between apps). */
    HOURLY,

    /** One row per record in `health_records` with its fields in `health_record_values`. */
    RECORD,

    /** `activity_sessions` and their details. */
    EXERCISE,

    /** `sleep_sessions` and `sleep_stages`. */
    SLEEP,

    /** A second database kept out of Android backup (H4, HCD-09). */
    SENSITIVE,
}

/** Groups for the permission screen and Settings (HCD-12). */
enum class HealthDataGroup { ACTIVITY, BODY, VITALS, SLEEP, NUTRITION, CYCLE, MINDFULNESS }

/**
 * HCD-02: every Health Connect data type the app knows (connect-client 1.1.0), whether or not it is read yet. A type is
 * imported once an importer for it exists and its permission is granted; adding one needs no schema change.
 * [priority]: lower is imported first (steps and exercise, then sleep, then the rest).
 * Medical records are left out on purpose (H3, 2026-12-06).
 */
@Suppress("MagicNumber") // the priorities are this table's data
enum class HealthDataType(val key: String, val storage: HealthStorage, val group: HealthDataGroup, val priority: Int) {
    STEPS("steps", HealthStorage.HOURLY, HealthDataGroup.ACTIVITY, 0),
    EXERCISE("exercise", HealthStorage.EXERCISE, HealthDataGroup.ACTIVITY, 1),
    SLEEP("sleep", HealthStorage.SLEEP, HealthDataGroup.SLEEP, 2),

    DISTANCE("distance", HealthStorage.HOURLY, HealthDataGroup.ACTIVITY, 3),
    ACTIVE_CALORIES("active_calories", HealthStorage.HOURLY, HealthDataGroup.ACTIVITY, 3),
    TOTAL_CALORIES("total_calories", HealthStorage.HOURLY, HealthDataGroup.ACTIVITY, 3),
    FLOORS("floors", HealthStorage.HOURLY, HealthDataGroup.ACTIVITY, 3),
    ELEVATION_GAINED("elevation_gained", HealthStorage.HOURLY, HealthDataGroup.ACTIVITY, 3),
    WHEELCHAIR_PUSHES("wheelchair_pushes", HealthStorage.HOURLY, HealthDataGroup.ACTIVITY, 3),
    HEART_RATE("heart_rate", HealthStorage.HOURLY, HealthDataGroup.VITALS, 3),
    SPEED("speed", HealthStorage.HOURLY, HealthDataGroup.ACTIVITY, 4),
    POWER("power", HealthStorage.HOURLY, HealthDataGroup.ACTIVITY, 4),
    STEPS_CADENCE("steps_cadence", HealthStorage.HOURLY, HealthDataGroup.ACTIVITY, 4),
    CYCLING_CADENCE("cycling_cadence", HealthStorage.HOURLY, HealthDataGroup.ACTIVITY, 4),
    HYDRATION("hydration", HealthStorage.RECORD, HealthDataGroup.NUTRITION, 5),
    NUTRITION("nutrition", HealthStorage.RECORD, HealthDataGroup.NUTRITION, 5),

    WEIGHT("weight", HealthStorage.RECORD, HealthDataGroup.BODY, 5),
    HEIGHT("height", HealthStorage.RECORD, HealthDataGroup.BODY, 5),
    BODY_FAT("body_fat", HealthStorage.RECORD, HealthDataGroup.BODY, 5),
    LEAN_BODY_MASS("lean_body_mass", HealthStorage.RECORD, HealthDataGroup.BODY, 5),
    BONE_MASS("bone_mass", HealthStorage.RECORD, HealthDataGroup.BODY, 5),
    BODY_WATER_MASS("body_water_mass", HealthStorage.RECORD, HealthDataGroup.BODY, 5),
    BASAL_METABOLIC_RATE("basal_metabolic_rate", HealthStorage.RECORD, HealthDataGroup.BODY, 5),

    RESTING_HEART_RATE("resting_heart_rate", HealthStorage.RECORD, HealthDataGroup.VITALS, 5),
    HEART_RATE_VARIABILITY("heart_rate_variability", HealthStorage.RECORD, HealthDataGroup.VITALS, 5),
    BLOOD_PRESSURE("blood_pressure", HealthStorage.RECORD, HealthDataGroup.VITALS, 5),
    BLOOD_GLUCOSE("blood_glucose", HealthStorage.RECORD, HealthDataGroup.VITALS, 5),
    OXYGEN_SATURATION("oxygen_saturation", HealthStorage.RECORD, HealthDataGroup.VITALS, 5),
    RESPIRATORY_RATE("respiratory_rate", HealthStorage.RECORD, HealthDataGroup.VITALS, 5),
    BODY_TEMPERATURE("body_temperature", HealthStorage.RECORD, HealthDataGroup.VITALS, 5),
    BASAL_BODY_TEMPERATURE("basal_body_temperature", HealthStorage.RECORD, HealthDataGroup.VITALS, 5),
    SKIN_TEMPERATURE("skin_temperature", HealthStorage.RECORD, HealthDataGroup.VITALS, 5),
    VO2_MAX("vo2_max", HealthStorage.RECORD, HealthDataGroup.VITALS, 5),

    MINDFULNESS("mindfulness", HealthStorage.RECORD, HealthDataGroup.MINDFULNESS, 6),
    PLANNED_EXERCISE("planned_exercise", HealthStorage.RECORD, HealthDataGroup.ACTIVITY, 6),

    MENSTRUATION_PERIOD("menstruation_period", HealthStorage.SENSITIVE, HealthDataGroup.CYCLE, 7),
    MENSTRUATION_FLOW("menstruation_flow", HealthStorage.SENSITIVE, HealthDataGroup.CYCLE, 7),
    INTERMENSTRUAL_BLEEDING("intermenstrual_bleeding", HealthStorage.SENSITIVE, HealthDataGroup.CYCLE, 7),
    CERVICAL_MUCUS("cervical_mucus", HealthStorage.SENSITIVE, HealthDataGroup.CYCLE, 7),
    OVULATION_TEST("ovulation_test", HealthStorage.SENSITIVE, HealthDataGroup.CYCLE, 7),
    SEXUAL_ACTIVITY("sexual_activity", HealthStorage.SENSITIVE, HealthDataGroup.CYCLE, 7),
    ;

    /**
     * The import's bookkeeping keys (DataStore `health_sync`). Steps and exercise keep the keys used since FIT-06
     * (`metric:steps`, `activity:<type>`), so their imported state survives; the others get one key per type.
     * Exercise also has [EXERCISE_ALL_ITEM] (HCD-07): every exercise type with its details and per-session values.
     * Installs that imported only walks and rides lack it, so their exercise history is read once more.
     */
    val itemKeys: Set<String>
        get() = when (this) {
            STEPS -> setOf("metric:steps")

            EXERCISE ->
                TrackedFitnessData.activities.mapTo(LinkedHashSet()) { "activity:${it.key}" } + EXERCISE_ALL_ITEM

            SLEEP -> setOf("sleep")

            else -> when (storage) {
                HealthStorage.HOURLY -> setOf("metric:$key")
                else -> setOf("record:$key")
            }
        }

    companion object {
        const val EXERCISE_ALL_ITEM = "exercise:all"

        /** Types whose samples are kept only as summaries (H1, HCD-08): hourly, and per record in its values. */
        val SERIES: Set<HealthDataType>
            get() = setOf(HEART_RATE, SPEED, POWER, STEPS_CADENCE, CYCLING_CADENCE, SKIN_TEMPERATURE)

        fun fromKey(key: String): HealthDataType? = entries.firstOrNull { it.key == key }

        /** The type an import item key belongs to; null for an unknown key. */
        fun ofItem(itemKey: String): HealthDataType? = entries.firstOrNull { itemKey in it.itemKeys }

        /** HCD-12: the types whose every item key is in [importedItems]. */
        fun importedTypes(importedItems: Set<String>): Set<HealthDataType> =
            entries.filterTo(LinkedHashSet()) { importedItems.containsAll(it.itemKeys) }
    }
}
