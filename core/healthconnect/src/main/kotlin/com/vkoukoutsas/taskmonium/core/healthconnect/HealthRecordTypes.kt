package com.vkoukoutsas.taskmonium.core.healthconnect

import androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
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
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.FloorsClimbedRecord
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
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.WheelchairPushesRecord
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import kotlin.reflect.KClass

/** HCD-02: the Health Connect record class behind each [HealthDataType]; the only place that maps the two. */
@Suppress("CyclomaticComplexMethod") // one branch per type is the point
@OptIn(ExperimentalMindfulnessSessionApi::class)
internal fun HealthDataType.recordClass(): KClass<out Record> = when (this) {
    HealthDataType.STEPS -> StepsRecord::class
    HealthDataType.EXERCISE -> ExerciseSessionRecord::class
    HealthDataType.SLEEP -> SleepSessionRecord::class
    HealthDataType.DISTANCE -> DistanceRecord::class
    HealthDataType.ACTIVE_CALORIES -> ActiveCaloriesBurnedRecord::class
    HealthDataType.TOTAL_CALORIES -> TotalCaloriesBurnedRecord::class
    HealthDataType.FLOORS -> FloorsClimbedRecord::class
    HealthDataType.ELEVATION_GAINED -> ElevationGainedRecord::class
    HealthDataType.WHEELCHAIR_PUSHES -> WheelchairPushesRecord::class
    HealthDataType.HEART_RATE -> HeartRateRecord::class
    HealthDataType.SPEED -> SpeedRecord::class
    HealthDataType.POWER -> PowerRecord::class
    HealthDataType.STEPS_CADENCE -> StepsCadenceRecord::class
    HealthDataType.CYCLING_CADENCE -> CyclingPedalingCadenceRecord::class
    HealthDataType.HYDRATION -> HydrationRecord::class
    HealthDataType.NUTRITION -> NutritionRecord::class
    HealthDataType.WEIGHT -> WeightRecord::class
    HealthDataType.HEIGHT -> HeightRecord::class
    HealthDataType.BODY_FAT -> BodyFatRecord::class
    HealthDataType.LEAN_BODY_MASS -> LeanBodyMassRecord::class
    HealthDataType.BONE_MASS -> BoneMassRecord::class
    HealthDataType.BODY_WATER_MASS -> BodyWaterMassRecord::class
    HealthDataType.BASAL_METABOLIC_RATE -> BasalMetabolicRateRecord::class
    HealthDataType.RESTING_HEART_RATE -> RestingHeartRateRecord::class
    HealthDataType.HEART_RATE_VARIABILITY -> HeartRateVariabilityRmssdRecord::class
    HealthDataType.BLOOD_PRESSURE -> BloodPressureRecord::class
    HealthDataType.BLOOD_GLUCOSE -> BloodGlucoseRecord::class
    HealthDataType.OXYGEN_SATURATION -> OxygenSaturationRecord::class
    HealthDataType.RESPIRATORY_RATE -> RespiratoryRateRecord::class
    HealthDataType.BODY_TEMPERATURE -> BodyTemperatureRecord::class
    HealthDataType.BASAL_BODY_TEMPERATURE -> BasalBodyTemperatureRecord::class
    HealthDataType.SKIN_TEMPERATURE -> SkinTemperatureRecord::class
    HealthDataType.VO2_MAX -> Vo2MaxRecord::class
    HealthDataType.MINDFULNESS -> MindfulnessSessionRecord::class
    HealthDataType.PLANNED_EXERCISE -> PlannedExerciseSessionRecord::class
    HealthDataType.MENSTRUATION_PERIOD -> MenstruationPeriodRecord::class
    HealthDataType.MENSTRUATION_FLOW -> MenstruationFlowRecord::class
    HealthDataType.INTERMENSTRUAL_BLEEDING -> IntermenstrualBleedingRecord::class
    HealthDataType.CERVICAL_MUCUS -> CervicalMucusRecord::class
    HealthDataType.OVULATION_TEST -> OvulationTestRecord::class
    HealthDataType.SEXUAL_ACTIVITY -> SexualActivityRecord::class
}

/** The Health Connect read permission for this type (several types can share one, e.g. menstruation). */
internal fun HealthDataType.readPermission(): String = HealthPermission.getReadPermission(recordClass())

/** The catalog type of a record class; null for a class the catalog doesn't know. */
internal fun typeOfRecordClass(recordClass: KClass<out Record>): HealthDataType? =
    HealthDataType.entries.firstOrNull { it.recordClass() == recordClass }

/**
 * The time a record starts (an instant record's time). Listed per class: the client's IntervalRecord and
 * InstantaneousRecord are internal, and reflection would not survive R8.
 */
@Suppress("CyclomaticComplexMethod", "LongMethod")
@OptIn(ExperimentalMindfulnessSessionApi::class)
internal fun Record.startMillis(): Long? = when (this) {
    is StepsRecord -> startTime
    is ExerciseSessionRecord -> startTime
    is SleepSessionRecord -> startTime
    is DistanceRecord -> startTime
    is ActiveCaloriesBurnedRecord -> startTime
    is TotalCaloriesBurnedRecord -> startTime
    is FloorsClimbedRecord -> startTime
    is ElevationGainedRecord -> startTime
    is WheelchairPushesRecord -> startTime
    is HeartRateRecord -> startTime
    is SpeedRecord -> startTime
    is PowerRecord -> startTime
    is StepsCadenceRecord -> startTime
    is CyclingPedalingCadenceRecord -> startTime
    is HydrationRecord -> startTime
    is NutritionRecord -> startTime
    is SkinTemperatureRecord -> startTime
    is MindfulnessSessionRecord -> startTime
    is PlannedExerciseSessionRecord -> startTime
    is MenstruationPeriodRecord -> startTime
    is WeightRecord -> time
    is HeightRecord -> time
    is BodyFatRecord -> time
    is LeanBodyMassRecord -> time
    is BoneMassRecord -> time
    is BodyWaterMassRecord -> time
    is BasalMetabolicRateRecord -> time
    is RestingHeartRateRecord -> time
    is HeartRateVariabilityRmssdRecord -> time
    is BloodPressureRecord -> time
    is BloodGlucoseRecord -> time
    is OxygenSaturationRecord -> time
    is RespiratoryRateRecord -> time
    is BodyTemperatureRecord -> time
    is BasalBodyTemperatureRecord -> time
    is Vo2MaxRecord -> time
    is MenstruationFlowRecord -> time
    is IntermenstrualBleedingRecord -> time
    is CervicalMucusRecord -> time
    is OvulationTestRecord -> time
    is SexualActivityRecord -> time
    else -> null
}?.toEpochMilli()
