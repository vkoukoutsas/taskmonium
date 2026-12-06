package com.vkoukoutsas.taskmonium.core.healthconnect

import androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi
import androidx.health.connect.client.records.BasalBodyTemperatureRecord
import androidx.health.connect.client.records.BasalMetabolicRateRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.BodyWaterMassRecord
import androidx.health.connect.client.records.BoneMassRecord
import androidx.health.connect.client.records.CervicalMucusRecord
import androidx.health.connect.client.records.CyclingPedalingCadenceRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.HydrationRecord
import androidx.health.connect.client.records.IntermenstrualBleedingRecord
import androidx.health.connect.client.records.LeanBodyMassRecord
import androidx.health.connect.client.records.MenstruationFlowRecord
import androidx.health.connect.client.records.MenstruationPeriodRecord
import androidx.health.connect.client.records.MindfulnessSessionRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.OvulationTestRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.PlannedExerciseSessionRecord
import androidx.health.connect.client.records.PowerRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SexualActivityRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.SpeedRecord
import androidx.health.connect.client.records.StepsCadenceRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.units.Mass
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.SleepStage
import java.time.Instant
import java.time.ZoneOffset

/**
 * HCD-05/08/09: one mapper per record class. Every field and enum is kept; units are fixed per field (kg, m, %, mmHg,
 * mmol/L, °C, L, kcal, kcal/day, g, ms, bpm, m/s, W). Enums are stored as Health Connect's int. Series records keep
 * only `<field>_avg/_min/_max` and `sample_count` (H1): their samples are never stored.
 */
@OptIn(ExperimentalMindfulnessSessionApi::class)
@Suppress("CyclomaticComplexMethod", "LongMethod") // one branch per record class
internal fun Record.toRecordData(): HealthRecordData? = when (this) {
    is WeightRecord -> instant(HealthDataType.WEIGHT, time, zoneOffset, mapOf("weight_kg" to weight.inKilograms))

    is HeightRecord -> instant(HealthDataType.HEIGHT, time, zoneOffset, mapOf("height_m" to height.inMeters))

    is BodyFatRecord -> instant(HealthDataType.BODY_FAT, time, zoneOffset, mapOf("percent" to percentage.value))

    is LeanBodyMassRecord -> instant(HealthDataType.LEAN_BODY_MASS, time, zoneOffset, mapOf("mass_kg" to mass.inKg()))

    is BoneMassRecord -> instant(HealthDataType.BONE_MASS, time, zoneOffset, mapOf("mass_kg" to mass.inKg()))

    is BodyWaterMassRecord -> instant(HealthDataType.BODY_WATER_MASS, time, zoneOffset, mapOf("mass_kg" to mass.inKg()))

    is BasalMetabolicRateRecord -> instant(
        HealthDataType.BASAL_METABOLIC_RATE,
        time,
        zoneOffset,
        mapOf("bmr_kcal_per_day" to basalMetabolicRate.inKilocaloriesPerDay),
    )

    is RestingHeartRateRecord ->
        instant(HealthDataType.RESTING_HEART_RATE, time, zoneOffset, mapOf("bpm" to beatsPerMinute.toDouble()))

    is HeartRateVariabilityRmssdRecord ->
        instant(
            HealthDataType.HEART_RATE_VARIABILITY,
            time,
            zoneOffset,
            mapOf("rmssd_ms" to heartRateVariabilityMillis),
        )

    is BloodPressureRecord -> instant(
        HealthDataType.BLOOD_PRESSURE,
        time,
        zoneOffset,
        mapOf(
            "systolic_mmhg" to systolic.inMillimetersOfMercury,
            "diastolic_mmhg" to diastolic.inMillimetersOfMercury,
            "body_position" to bodyPosition.toDouble(),
            "measurement_location" to measurementLocation.toDouble(),
        ),
    )

    is BloodGlucoseRecord -> instant(
        HealthDataType.BLOOD_GLUCOSE,
        time,
        zoneOffset,
        mapOf(
            "level_mmol_l" to level.inMillimolesPerLiter,
            "specimen_source" to specimenSource.toDouble(),
            "meal_type" to mealType.toDouble(),
            "relation_to_meal" to relationToMeal.toDouble(),
        ),
    )

    is OxygenSaturationRecord ->
        instant(HealthDataType.OXYGEN_SATURATION, time, zoneOffset, mapOf("percent" to percentage.value))

    is RespiratoryRateRecord ->
        instant(HealthDataType.RESPIRATORY_RATE, time, zoneOffset, mapOf("breaths_per_min" to rate))

    is BodyTemperatureRecord -> instant(
        HealthDataType.BODY_TEMPERATURE,
        time,
        zoneOffset,
        mapOf("temperature_c" to temperature.inCelsius, "measurement_location" to measurementLocation.toDouble()),
    )

    is BasalBodyTemperatureRecord -> instant(
        HealthDataType.BASAL_BODY_TEMPERATURE,
        time,
        zoneOffset,
        mapOf("temperature_c" to temperature.inCelsius, "measurement_location" to measurementLocation.toDouble()),
    )

    is Vo2MaxRecord -> instant(
        HealthDataType.VO2_MAX,
        time,
        zoneOffset,
        mapOf(
            "vo2_ml_per_min_kg" to vo2MillilitersPerMinuteKilogram,
            "measurement_method" to measurementMethod.toDouble(),
        ),
    )

    is SkinTemperatureRecord -> interval(
        HealthDataType.SKIN_TEMPERATURE,
        startTime,
        endTime,
        startZoneOffset,
        endZoneOffset,
        buildMap {
            baseline?.let { put("baseline_c", it.inCelsius) }
            put("measurement_location", measurementLocation.toDouble())
            putAll(seriesSummary("delta_c", deltas.map { it.delta.inCelsius }))
        },
    )

    is HydrationRecord ->
        interval(
            HealthDataType.HYDRATION,
            startTime,
            endTime,
            startZoneOffset,
            endZoneOffset,
            mapOf("volume_l" to volume.inLiters),
        )

    is NutritionRecord -> interval(
        HealthDataType.NUTRITION,
        startTime,
        endTime,
        startZoneOffset,
        endZoneOffset,
        nutritionNumbers(),
        texts = listOfNotNull(name?.let { "name" to it }).toMap(),
    )

    is MindfulnessSessionRecord -> interval(
        HealthDataType.MINDFULNESS,
        startTime,
        endTime,
        startZoneOffset,
        endZoneOffset,
        mapOf("mindfulness_session_type" to mindfulnessSessionType.toDouble()),
        title = title,
        notes = notes,
    )

    is PlannedExerciseSessionRecord -> interval(
        HealthDataType.PLANNED_EXERCISE,
        startTime,
        endTime,
        startZoneOffset,
        endZoneOffset,
        mapOf("exercise_type" to exerciseType.toDouble()),
        texts = listOfNotNull(
            completedExerciseSessionId?.let { "completed_session_id" to it },
            "exercise_key" to exerciseTypeKey(exerciseType),
        ).toMap(),
        title = title,
        notes = notes,
        payload = plannedBlocksJson(blocks),
    )

    is HeartRateRecord -> interval(
        HealthDataType.HEART_RATE,
        startTime,
        endTime,
        startZoneOffset,
        endZoneOffset,
        seriesSummary("bpm", samples.map { it.beatsPerMinute.toDouble() }),
    )

    is SpeedRecord -> interval(
        HealthDataType.SPEED,
        startTime,
        endTime,
        startZoneOffset,
        endZoneOffset,
        seriesSummary("speed_mps", samples.map { it.speed.inMetersPerSecond }),
    )

    is PowerRecord -> interval(
        HealthDataType.POWER,
        startTime,
        endTime,
        startZoneOffset,
        endZoneOffset,
        seriesSummary("power_w", samples.map { it.power.inWatts }),
    )

    is StepsCadenceRecord -> interval(
        HealthDataType.STEPS_CADENCE,
        startTime,
        endTime,
        startZoneOffset,
        endZoneOffset,
        seriesSummary("steps_per_min", samples.map { it.rate }),
    )

    is CyclingPedalingCadenceRecord -> interval(
        HealthDataType.CYCLING_CADENCE,
        startTime,
        endTime,
        startZoneOffset,
        endZoneOffset,
        seriesSummary("rpm", samples.map { it.revolutionsPerMinute }),
    )

    // HCD-09: cycle tracking and sexual activity (stored in health_sensitive.db).
    is MenstruationPeriodRecord ->
        interval(HealthDataType.MENSTRUATION_PERIOD, startTime, endTime, startZoneOffset, endZoneOffset, emptyMap())

    is MenstruationFlowRecord ->
        instant(HealthDataType.MENSTRUATION_FLOW, time, zoneOffset, mapOf("flow" to flow.toDouble()))

    is IntermenstrualBleedingRecord -> instant(HealthDataType.INTERMENSTRUAL_BLEEDING, time, zoneOffset, emptyMap())

    is CervicalMucusRecord -> instant(
        HealthDataType.CERVICAL_MUCUS,
        time,
        zoneOffset,
        mapOf("appearance" to appearance.toDouble(), "sensation" to sensation.toDouble()),
    )

    is OvulationTestRecord ->
        instant(HealthDataType.OVULATION_TEST, time, zoneOffset, mapOf("result" to result.toDouble()))

    is SexualActivityRecord ->
        instant(HealthDataType.SEXUAL_ACTIVITY, time, zoneOffset, mapOf("protection_used" to protectionUsed.toDouble()))

    else -> null
}

/** H1 / HCD-08: a series as four numbers, whatever its length; nothing for an empty series. */
internal fun seriesSummary(field: String, values: List<Double>): Map<String, Double> = if (values.isEmpty()) {
    emptyMap()
} else {
    mapOf(
        "${field}_avg" to values.average(),
        "${field}_min" to values.min(),
        "${field}_max" to values.max(),
        "sample_count" to values.size.toDouble(),
    )
}

internal fun SleepSessionRecord.toHealthSleep(): HealthSleep = HealthSleep(
    id = metadata.id,
    startMillis = startTime.toEpochMilli(),
    endMillis = endTime.toEpochMilli(),
    startZoneOffsetSeconds = startZoneOffset?.totalSeconds,
    endZoneOffsetSeconds = endZoneOffset?.totalSeconds,
    title = title,
    notes = notes,
    sourcePackage = metadata.dataOrigin.packageName,
    recordingMethod = metadata.recordingMethod,
    deviceType = metadata.device?.type,
    lastModifiedMillis = metadata.lastModifiedTime.toEpochMilli(),
    stages = stages.map { SleepStage(it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.stage) },
)

private fun Record.instant(
    type: HealthDataType,
    time: Instant,
    offset: ZoneOffset?,
    numbers: Map<String, Double>,
): HealthRecordData = interval(type, time, time, offset, offset, numbers)

@Suppress("LongParameterList") // the record's columns
private fun Record.interval(
    type: HealthDataType,
    start: Instant,
    end: Instant,
    startOffset: ZoneOffset?,
    endOffset: ZoneOffset?,
    numbers: Map<String, Double>,
    texts: Map<String, String> = emptyMap(),
    title: String? = null,
    notes: String? = null,
    payload: String? = null,
): HealthRecordData = HealthRecordData(
    id = metadata.id,
    type = type,
    startMillis = start.toEpochMilli(),
    endMillis = end.toEpochMilli(),
    startZoneOffsetSeconds = startOffset?.totalSeconds,
    endZoneOffsetSeconds = endOffset?.totalSeconds,
    sourcePackage = metadata.dataOrigin.packageName,
    recordingMethod = metadata.recordingMethod,
    deviceType = metadata.device?.type,
    lastModifiedMillis = metadata.lastModifiedTime.toEpochMilli(),
    numbers = numbers,
    texts = texts,
    title = title,
    notes = notes,
    payload = payload,
)

private fun Mass.inKg(): Double = inKilograms

private fun NutritionRecord.nutritionNumbers(): Map<String, Double> = buildMap {
    energy?.let { put("energy_kcal", it.inKilocalories) }
    energyFromFat?.let { put("energy_from_fat_kcal", it.inKilocalories) }
    val masses = mapOf(
        "protein_g" to protein, "total_fat_g" to totalFat, "saturated_fat_g" to saturatedFat,
        "unsaturated_fat_g" to unsaturatedFat, "monounsaturated_fat_g" to monounsaturatedFat,
        "polyunsaturated_fat_g" to polyunsaturatedFat, "trans_fat_g" to transFat, "cholesterol_g" to cholesterol,
        "total_carbohydrate_g" to totalCarbohydrate, "sugar_g" to sugar, "dietary_fiber_g" to dietaryFiber,
        "sodium_g" to sodium, "potassium_g" to potassium, "caffeine_g" to caffeine, "calcium_g" to calcium,
        "chloride_g" to chloride, "chromium_g" to chromium, "copper_g" to copper, "iodine_g" to iodine,
        "iron_g" to iron, "magnesium_g" to magnesium, "manganese_g" to manganese, "molybdenum_g" to molybdenum,
        "phosphorus_g" to phosphorus, "selenium_g" to selenium, "zinc_g" to zinc, "biotin_g" to biotin,
        "folate_g" to folate, "folic_acid_g" to folicAcid, "niacin_g" to niacin,
        "pantothenic_acid_g" to pantothenicAcid, "riboflavin_g" to riboflavin, "thiamin_g" to thiamin,
        "vitamin_a_g" to vitaminA, "vitamin_b6_g" to vitaminB6, "vitamin_b12_g" to vitaminB12,
        "vitamin_c_g" to vitaminC, "vitamin_d_g" to vitaminD, "vitamin_e_g" to vitaminE, "vitamin_k_g" to vitaminK,
    )
    masses.forEach { (key, mass) -> mass?.let { put(key, it.inGrams) } }
    put("meal_type", mealType.toDouble())
}
