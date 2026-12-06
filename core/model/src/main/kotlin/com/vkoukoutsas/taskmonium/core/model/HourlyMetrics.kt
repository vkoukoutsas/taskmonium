package com.vkoukoutsas.taskmonium.core.model

/** How hours of a metric combine over a longer period (HCD-04). */
enum class HourlyKind {
    /** Totals: steps, distance, calories, durations, nutrients. */
    SUM,

    /** An average: weighted by [HourlyMetric.weightKey]'s hourly counts when the metric has one. */
    AVG,
    MIN,
    MAX,

    /** A number of measurements: summed. */
    COUNT,
}

/**
 * HCD-04: one value stored per hour in `fitness_hourly` under [key], read from Health Connect's aggregate API (which
 * removes the overlap between apps). [unit] is fixed per key. A missing hour means "no data", never 0.
 */
data class HourlyMetric(
    val key: String,
    val type: HealthDataType,
    val kind: HourlyKind,
    val unit: String,
    /** For [HourlyKind.AVG]: the key whose hourly value is the number of measurements behind each average. */
    val weightKey: String? = null,
)

/** One stored hour of a metric with the weight its average carries (null: unweighted). */
data class HourSample(val value: Double, val weight: Double? = null)

/** HCD-04: every hourly metric, and how a period's hours combine. */
object HourlyMetrics {
    private const val HR_COUNT = "heart_rate_count"

    val ALL: List<HourlyMetric> = listOf(
        HourlyMetric(FitnessMetric.STEPS.key, HealthDataType.STEPS, HourlyKind.SUM, "count"),
        HourlyMetric("distance_m", HealthDataType.DISTANCE, HourlyKind.SUM, "m"),
        HourlyMetric("active_kcal", HealthDataType.ACTIVE_CALORIES, HourlyKind.SUM, "kcal"),
        HourlyMetric("total_kcal", HealthDataType.TOTAL_CALORIES, HourlyKind.SUM, "kcal"),
        HourlyMetric("basal_kcal", HealthDataType.BASAL_METABOLIC_RATE, HourlyKind.SUM, "kcal"),
        HourlyMetric("floors", HealthDataType.FLOORS, HourlyKind.SUM, "floors"),
        HourlyMetric("elevation_m", HealthDataType.ELEVATION_GAINED, HourlyKind.SUM, "m"),
        HourlyMetric("wheelchair_pushes", HealthDataType.WHEELCHAIR_PUSHES, HourlyKind.SUM, "count"),
        HourlyMetric("hydration_l", HealthDataType.HYDRATION, HourlyKind.SUM, "L"),
        HourlyMetric("exercise_ms", HealthDataType.EXERCISE, HourlyKind.SUM, "ms"),
        HourlyMetric("sleep_ms", HealthDataType.SLEEP, HourlyKind.SUM, "ms"),
        // No hourly mindfulness total: Health Connect client 1.1.0 rejects that aggregate on the platform
        // ("Unsupported aggregation type MindfulnessSession_duration"); sessions are stored as records.
        HourlyMetric("heart_rate_bpm_avg", HealthDataType.HEART_RATE, HourlyKind.AVG, "bpm", weightKey = HR_COUNT),
        HourlyMetric("heart_rate_bpm_min", HealthDataType.HEART_RATE, HourlyKind.MIN, "bpm"),
        HourlyMetric("heart_rate_bpm_max", HealthDataType.HEART_RATE, HourlyKind.MAX, "bpm"),
        HourlyMetric(HR_COUNT, HealthDataType.HEART_RATE, HourlyKind.COUNT, "count"),
        HourlyMetric("resting_heart_rate_bpm_avg", HealthDataType.RESTING_HEART_RATE, HourlyKind.AVG, "bpm"),
        HourlyMetric("resting_heart_rate_bpm_min", HealthDataType.RESTING_HEART_RATE, HourlyKind.MIN, "bpm"),
        HourlyMetric("resting_heart_rate_bpm_max", HealthDataType.RESTING_HEART_RATE, HourlyKind.MAX, "bpm"),
        HourlyMetric("speed_mps_avg", HealthDataType.SPEED, HourlyKind.AVG, "m/s"),
        HourlyMetric("speed_mps_min", HealthDataType.SPEED, HourlyKind.MIN, "m/s"),
        HourlyMetric("speed_mps_max", HealthDataType.SPEED, HourlyKind.MAX, "m/s"),
        HourlyMetric("power_w_avg", HealthDataType.POWER, HourlyKind.AVG, "W"),
        HourlyMetric("power_w_min", HealthDataType.POWER, HourlyKind.MIN, "W"),
        HourlyMetric("power_w_max", HealthDataType.POWER, HourlyKind.MAX, "W"),
        HourlyMetric("steps_cadence_avg", HealthDataType.STEPS_CADENCE, HourlyKind.AVG, "steps/min"),
        HourlyMetric("steps_cadence_min", HealthDataType.STEPS_CADENCE, HourlyKind.MIN, "steps/min"),
        HourlyMetric("steps_cadence_max", HealthDataType.STEPS_CADENCE, HourlyKind.MAX, "steps/min"),
        HourlyMetric("cycling_rpm_avg", HealthDataType.CYCLING_CADENCE, HourlyKind.AVG, "rpm"),
        HourlyMetric("cycling_rpm_min", HealthDataType.CYCLING_CADENCE, HourlyKind.MIN, "rpm"),
        HourlyMetric("cycling_rpm_max", HealthDataType.CYCLING_CADENCE, HourlyKind.MAX, "rpm"),
    ) +
        NutritionFields.ALL.map {
            HourlyMetric("nutrition_${it.key}", HealthDataType.NUTRITION, HourlyKind.SUM, it.unit)
        }

    private val byKey: Map<String, HourlyMetric> = ALL.associateBy { it.key }

    fun of(type: HealthDataType): List<HourlyMetric> = ALL.filter { it.type == type }

    fun byKey(key: String): HourlyMetric? = byKey[key]

    /**
     * A period's value from its stored hours: sum, (count-weighted) average, min or max. No hours = null ("no data"),
     * never 0. An average without weights (or with no positive weight) is the plain mean of the hours.
     */
    fun aggregate(metric: HourlyMetric, hours: List<HourSample>): Double? {
        if (hours.isEmpty()) return null
        return when (metric.kind) {
            HourlyKind.SUM, HourlyKind.COUNT -> hours.sumOf { it.value }

            HourlyKind.MIN -> hours.minOf { it.value }

            HourlyKind.MAX -> hours.maxOf { it.value }

            HourlyKind.AVG -> {
                val weighted = hours.filter { (it.weight ?: 0.0) > 0 }
                val total = weighted.sumOf { it.weight ?: 0.0 }
                if (weighted.size == hours.size && total > 0) {
                    weighted.sumOf { it.value * (it.weight ?: 0.0) } / total
                } else {
                    hours.map { it.value }.average()
                }
            }
        }
    }
}

/**
 * HCD-07: values stored per exercise session in `activity_session_values`, aggregated over the session from its own
 * app only. Each comes from the type in [byKey]; it is asked for only when that type may be read.
 */
object SessionValueKeys {
    const val STEPS = "steps"
    const val DISTANCE_M = "distance_m"
    const val ACTIVE_KCAL = "active_kcal"
    const val TOTAL_KCAL = "total_kcal"
    const val HEART_RATE_AVG = "heart_rate_bpm_avg"
    const val HEART_RATE_MAX = "heart_rate_bpm_max"
    const val ELEVATION_M = "elevation_m"
    const val SPEED_AVG = "speed_mps_avg"
    const val SPEED_MAX = "speed_mps_max"
    const val POWER_AVG = "power_w_avg"
    const val POWER_MAX = "power_w_max"
    const val STEPS_CADENCE_AVG = "steps_cadence_avg"
    const val CYCLING_RPM_AVG = "cycling_rpm_avg"

    val byKey: Map<String, HealthDataType> = mapOf(
        STEPS to HealthDataType.STEPS,
        DISTANCE_M to HealthDataType.DISTANCE,
        ACTIVE_KCAL to HealthDataType.ACTIVE_CALORIES,
        TOTAL_KCAL to HealthDataType.TOTAL_CALORIES,
        HEART_RATE_AVG to HealthDataType.HEART_RATE,
        HEART_RATE_MAX to HealthDataType.HEART_RATE,
        ELEVATION_M to HealthDataType.ELEVATION_GAINED,
        SPEED_AVG to HealthDataType.SPEED,
        SPEED_MAX to HealthDataType.SPEED,
        POWER_AVG to HealthDataType.POWER,
        POWER_MAX to HealthDataType.POWER,
        STEPS_CADENCE_AVG to HealthDataType.STEPS_CADENCE,
        CYCLING_RPM_AVG to HealthDataType.CYCLING_CADENCE,
    )

    /** The keys that may be asked for when [readable] types can be read. */
    fun readableKeys(readable: Set<HealthDataType>): Set<String> = byKey.filterValues { it in readable }.keys
}

/** Nutrition fields (HCD-04/05): the record's fields and the hourly totals share these keys and units. */
object NutritionFields {
    data class Field(val key: String, val unit: String)

    val ALL: List<Field> = listOf("energy_kcal", "energy_from_fat_kcal").map { Field(it, "kcal") } +
        listOf(
            "protein_g", "total_fat_g", "saturated_fat_g", "unsaturated_fat_g", "monounsaturated_fat_g",
            "polyunsaturated_fat_g", "trans_fat_g", "cholesterol_g", "total_carbohydrate_g", "sugar_g",
            "dietary_fiber_g", "sodium_g", "potassium_g", "caffeine_g", "calcium_g", "chloride_g", "chromium_g",
            "copper_g", "iodine_g", "iron_g", "magnesium_g", "manganese_g", "molybdenum_g", "phosphorus_g",
            "selenium_g", "zinc_g", "biotin_g", "folate_g", "folic_acid_g", "niacin_g", "pantothenic_acid_g",
            "riboflavin_g", "thiamin_g", "vitamin_a_g", "vitamin_b6_g", "vitamin_b12_g", "vitamin_c_g",
            "vitamin_d_g", "vitamin_e_g", "vitamin_k_g",
        ).map { Field(it, "g") }
}
