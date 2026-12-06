package com.vkoukoutsas.taskmonium.core.healthconnect

import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.aggregate.AggregationResult
import androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.MindfulnessSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WheelchairPushesRecord
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Power
import androidx.health.connect.client.units.Velocity
import androidx.health.connect.client.units.Volume
import com.vkoukoutsas.taskmonium.core.model.SessionValueKeys
import java.time.Duration

/**
 * HCD-04 / HCD-07: which Health Connect aggregate metric fills each stored key, in the key's fixed unit
 * ([com.vkoukoutsas.taskmonium.core.model.HourlyMetrics], [SessionValueKeys]). Values always come from the aggregate
 * API, which removes the overlap between apps; they are never summed from raw records.
 */
@OptIn(ExperimentalMindfulnessSessionApi::class)
internal object HealthAggregates {
    /** Every hourly key ([com.vkoukoutsas.taskmonium.core.model.HourlyMetric.key]) and its metric. */
    val HOURLY: Map<String, AggregateMetric<*>> = mapOf(
        "steps" to StepsRecord.COUNT_TOTAL,
        "distance_m" to DistanceRecord.DISTANCE_TOTAL,
        "active_kcal" to ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
        "total_kcal" to TotalCaloriesBurnedRecord.ENERGY_TOTAL,
        "basal_kcal" to BasalMetabolicRateRecord.BASAL_CALORIES_TOTAL,
        "floors" to FloorsClimbedRecord.FLOORS_CLIMBED_TOTAL,
        "elevation_m" to ElevationGainedRecord.ELEVATION_GAINED_TOTAL,
        "wheelchair_pushes" to WheelchairPushesRecord.COUNT_TOTAL,
        "hydration_l" to HydrationRecord.VOLUME_TOTAL,
        "exercise_ms" to ExerciseSessionRecord.EXERCISE_DURATION_TOTAL,
        "sleep_ms" to SleepSessionRecord.SLEEP_DURATION_TOTAL,
        "mindfulness_ms" to MindfulnessSessionRecord.MINDFULNESS_DURATION_TOTAL,
        "heart_rate_bpm_avg" to HeartRateRecord.BPM_AVG,
        "heart_rate_bpm_min" to HeartRateRecord.BPM_MIN,
        "heart_rate_bpm_max" to HeartRateRecord.BPM_MAX,
        "heart_rate_count" to HeartRateRecord.MEASUREMENTS_COUNT,
        "resting_heart_rate_bpm_avg" to RestingHeartRateRecord.BPM_AVG,
        "resting_heart_rate_bpm_min" to RestingHeartRateRecord.BPM_MIN,
        "resting_heart_rate_bpm_max" to RestingHeartRateRecord.BPM_MAX,
        "speed_mps_avg" to SpeedRecord.SPEED_AVG,
        "speed_mps_min" to SpeedRecord.SPEED_MIN,
        "speed_mps_max" to SpeedRecord.SPEED_MAX,
        "power_w_avg" to PowerRecord.POWER_AVG,
        "power_w_min" to PowerRecord.POWER_MIN,
        "power_w_max" to PowerRecord.POWER_MAX,
        "steps_cadence_avg" to StepsCadenceRecord.RATE_AVG,
        "steps_cadence_min" to StepsCadenceRecord.RATE_MIN,
        "steps_cadence_max" to StepsCadenceRecord.RATE_MAX,
        "cycling_rpm_avg" to CyclingPedalingCadenceRecord.RPM_AVG,
        "cycling_rpm_min" to CyclingPedalingCadenceRecord.RPM_MIN,
        "cycling_rpm_max" to CyclingPedalingCadenceRecord.RPM_MAX,
    ) + NUTRITION.mapKeys { (field, _) -> "nutrition_$field" }

    /** HCD-07: per-session values ([SessionValueKeys]). */
    val SESSION: Map<String, AggregateMetric<*>> = mapOf(
        SessionValueKeys.STEPS to StepsRecord.COUNT_TOTAL,
        SessionValueKeys.DISTANCE_M to DistanceRecord.DISTANCE_TOTAL,
        SessionValueKeys.ACTIVE_KCAL to ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL,
        SessionValueKeys.TOTAL_KCAL to TotalCaloriesBurnedRecord.ENERGY_TOTAL,
        SessionValueKeys.HEART_RATE_AVG to HeartRateRecord.BPM_AVG,
        SessionValueKeys.HEART_RATE_MAX to HeartRateRecord.BPM_MAX,
        SessionValueKeys.ELEVATION_M to ElevationGainedRecord.ELEVATION_GAINED_TOTAL,
        SessionValueKeys.SPEED_AVG to SpeedRecord.SPEED_AVG,
        SessionValueKeys.SPEED_MAX to SpeedRecord.SPEED_MAX,
        SessionValueKeys.POWER_AVG to PowerRecord.POWER_AVG,
        SessionValueKeys.POWER_MAX to PowerRecord.POWER_MAX,
        SessionValueKeys.STEPS_CADENCE_AVG to StepsCadenceRecord.RATE_AVG,
        SessionValueKeys.CYCLING_RPM_AVG to CyclingPedalingCadenceRecord.RPM_AVG,
    )

    /** The keys' values in [result], in each key's unit; keys without data are left out. */
    fun valuesOf(result: AggregationResult, keys: Map<String, AggregateMetric<*>>): Map<String, Double> = buildMap {
        keys.forEach { (key, metric) -> valueOf(result, metric)?.let { put(key, it) } }
    }

    private fun valueOf(result: AggregationResult, metric: AggregateMetric<*>): Double? =
        result[metric]?.let(::toDouble)

    /** A metric's value in the stored unit: m, kcal, L, ms, m/s, W, g; counts and rates as they are. */
    fun toDouble(value: Any): Double? = when (value) {
        is Long -> value.toDouble()
        is Int -> value.toDouble()
        is Double -> value
        is Length -> value.inMeters
        is Energy -> value.inKilocalories
        is Volume -> value.inLiters
        is Duration -> value.toMillis().toDouble()
        is Velocity -> value.inMetersPerSecond
        is Power -> value.inWatts
        is Mass -> value.inGrams
        else -> null
    }
}

/** Nutrition field key ([com.vkoukoutsas.taskmonium.core.model.NutritionFields]) → its total metric. */
private val NUTRITION: Map<String, AggregateMetric<*>> = mapOf(
    "energy_kcal" to NutritionRecord.ENERGY_TOTAL,
    "energy_from_fat_kcal" to NutritionRecord.ENERGY_FROM_FAT_TOTAL,
    "protein_g" to NutritionRecord.PROTEIN_TOTAL,
    "total_fat_g" to NutritionRecord.TOTAL_FAT_TOTAL,
    "saturated_fat_g" to NutritionRecord.SATURATED_FAT_TOTAL,
    "unsaturated_fat_g" to NutritionRecord.UNSATURATED_FAT_TOTAL,
    "monounsaturated_fat_g" to NutritionRecord.MONOUNSATURATED_FAT_TOTAL,
    "polyunsaturated_fat_g" to NutritionRecord.POLYUNSATURATED_FAT_TOTAL,
    "trans_fat_g" to NutritionRecord.TRANS_FAT_TOTAL,
    "cholesterol_g" to NutritionRecord.CHOLESTEROL_TOTAL,
    "total_carbohydrate_g" to NutritionRecord.TOTAL_CARBOHYDRATE_TOTAL,
    "sugar_g" to NutritionRecord.SUGAR_TOTAL,
    "dietary_fiber_g" to NutritionRecord.DIETARY_FIBER_TOTAL,
    "sodium_g" to NutritionRecord.SODIUM_TOTAL,
    "potassium_g" to NutritionRecord.POTASSIUM_TOTAL,
    "caffeine_g" to NutritionRecord.CAFFEINE_TOTAL,
    "calcium_g" to NutritionRecord.CALCIUM_TOTAL,
    "chloride_g" to NutritionRecord.CHLORIDE_TOTAL,
    "chromium_g" to NutritionRecord.CHROMIUM_TOTAL,
    "copper_g" to NutritionRecord.COPPER_TOTAL,
    "iodine_g" to NutritionRecord.IODINE_TOTAL,
    "iron_g" to NutritionRecord.IRON_TOTAL,
    "magnesium_g" to NutritionRecord.MAGNESIUM_TOTAL,
    "manganese_g" to NutritionRecord.MANGANESE_TOTAL,
    "molybdenum_g" to NutritionRecord.MOLYBDENUM_TOTAL,
    "phosphorus_g" to NutritionRecord.PHOSPHORUS_TOTAL,
    "selenium_g" to NutritionRecord.SELENIUM_TOTAL,
    "zinc_g" to NutritionRecord.ZINC_TOTAL,
    "biotin_g" to NutritionRecord.BIOTIN_TOTAL,
    "folate_g" to NutritionRecord.FOLATE_TOTAL,
    "folic_acid_g" to NutritionRecord.FOLIC_ACID_TOTAL,
    "niacin_g" to NutritionRecord.NIACIN_TOTAL,
    "pantothenic_acid_g" to NutritionRecord.PANTOTHENIC_ACID_TOTAL,
    "riboflavin_g" to NutritionRecord.RIBOFLAVIN_TOTAL,
    "thiamin_g" to NutritionRecord.THIAMIN_TOTAL,
    "vitamin_a_g" to NutritionRecord.VITAMIN_A_TOTAL,
    "vitamin_b6_g" to NutritionRecord.VITAMIN_B6_TOTAL,
    "vitamin_b12_g" to NutritionRecord.VITAMIN_B12_TOTAL,
    "vitamin_c_g" to NutritionRecord.VITAMIN_C_TOTAL,
    "vitamin_d_g" to NutritionRecord.VITAMIN_D_TOTAL,
    "vitamin_e_g" to NutritionRecord.VITAMIN_E_TOTAL,
    "vitamin_k_g" to NutritionRecord.VITAMIN_K_TOTAL,
)
