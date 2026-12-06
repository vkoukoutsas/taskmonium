package com.vkoukoutsas.taskmonium.core.healthconnect

import com.vkoukoutsas.taskmonium.core.model.ActivityType

/**
 * HCD-07: the stored activity key of each Health Connect exercise type (connect-client 1.1.0): the lowercase name of
 * its `EXERCISE_TYPE_*` constant. The four tracked types match [ActivityType.key]. A type this client doesn't know is
 * stored as `exercise_<int>`; `hc_type` keeps the raw int either way, so a later mapping needs no re-import.
 */
@Suppress("MagicNumber") // Health Connect's EXERCISE_TYPE_* values are this table's data
internal val EXERCISE_TYPE_KEYS: Map<Int, String> = mapOf(
    0 to "other_workout", 2 to "badminton", 4 to "baseball", 5 to "basketball", 8 to "biking",
    9 to "biking_stationary", 10 to "boot_camp", 11 to "boxing", 13 to "calisthenics", 14 to "cricket",
    16 to "dancing", 25 to "elliptical", 26 to "exercise_class", 27 to "fencing", 28 to "football_american",
    29 to "football_australian", 31 to "frisbee_disc", 32 to "golf", 33 to "guided_breathing", 34 to "gymnastics",
    35 to "handball", 36 to "high_intensity_interval_training", 37 to "hiking", 38 to "ice_hockey",
    39 to "ice_skating", 44 to "martial_arts", 46 to "paddling", 47 to "paragliding", 48 to "pilates",
    50 to "racquetball", 51 to "rock_climbing", 52 to "roller_hockey", 53 to "rowing", 54 to "rowing_machine",
    55 to "rugby", 56 to "running", 57 to "running_treadmill", 58 to "sailing", 59 to "scuba_diving",
    60 to "skating", 61 to "skiing", 62 to "snowboarding", 63 to "snowshoeing", 64 to "soccer", 65 to "softball",
    66 to "squash", 68 to "stair_climbing", 69 to "stair_climbing_machine", 70 to "strength_training",
    71 to "stretching", 72 to "surfing", 73 to "swimming_open_water", 74 to "swimming_pool", 75 to "table_tennis",
    76 to "tennis", 78 to "volleyball", 79 to "walking", 80 to "water_polo", 81 to "weightlifting",
    82 to "wheelchair", 83 to "yoga",
)

internal fun exerciseTypeKey(hcType: Int): String = EXERCISE_TYPE_KEYS[hcType] ?: "exercise_$hcType"

/** The tracked type of a Health Connect exercise type (the Fitness tab's four), else null. */
internal fun activityTypeOf(hcType: Int): ActivityType? = ActivityType.fromKey(exerciseTypeKey(hcType))
