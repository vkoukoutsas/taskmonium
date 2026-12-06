package com.vkoukoutsas.taskmonium.core.healthconnect

import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.ExerciseCompletionGoal
import androidx.health.connect.client.records.ExercisePerformanceTarget
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.MenstruationFlowRecord
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.PlannedExerciseBlock
import androidx.health.connect.client.records.PlannedExerciseStep
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Length
import androidx.health.connect.client.units.Mass
import androidx.health.connect.client.units.Pressure
import androidx.health.connect.client.units.kilocalories
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HourlyMetrics
import com.vkoukoutsas.taskmonium.core.model.NutritionFields
import com.vkoukoutsas.taskmonium.core.model.SessionValueKeys
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** HCD-04/05/07/08/09: record mappers, aggregate coverage and exercise keys, on the JVM. */
class HealthRecordMappersTest {
    private val t0: Instant = Instant.parse("2026-12-01T07:00:00Z")
    private val offset: ZoneOffset = ZoneOffset.ofHours(1)

    @Test
    fun `every hourly metric and session value has an aggregate metric`() {
        HourlyMetrics.ALL.forEach { assertThat(HealthAggregates.HOURLY).containsKey(it.key) }
        assertThat(HealthAggregates.HOURLY.keys).containsExactlyElementsIn(HourlyMetrics.ALL.map { it.key })
        assertThat(HealthAggregates.SESSION.keys).containsExactlyElementsIn(SessionValueKeys.byKey.keys)
        assertThat(NutritionFields.ALL.map { "nutrition_${it.key}" }.filterNot { it in HealthAggregates.HOURLY })
            .isEmpty()
    }

    @Test
    fun `units are converted to the stored ones`() {
        assertThat(HealthAggregates.toDouble(Length.kilometers(1.5))).isEqualTo(1500.0)
        assertThat(HealthAggregates.toDouble(Mass.milligrams(250.0))).isWithin(1e-9).of(0.25)
        assertThat(HealthAggregates.toDouble(Duration.ofMinutes(2))).isEqualTo(120_000.0)
        assertThat(HealthAggregates.toDouble(42L)).isEqualTo(42.0)
    }

    @Test
    fun `weight and blood pressure keep every field in fixed units`() {
        val weight = WeightRecord(t0, offset, Mass.kilograms(71.5), Metadata.manualEntryWithId("w"))
            .toRecordData()!!
        assertThat(weight.type).isEqualTo(HealthDataType.WEIGHT)
        assertThat(weight.id).isEqualTo("w")
        assertThat(weight.startMillis).isEqualTo(weight.endMillis)
        assertThat(weight.startZoneOffsetSeconds).isEqualTo(3600)
        assertThat(weight.numbers).containsExactly("weight_kg", 71.5)

        val bp = BloodPressureRecord(
            time = t0,
            zoneOffset = offset,
            metadata = Metadata.manualEntryWithId("bp"),
            systolic = Pressure.millimetersOfMercury(120.0),
            diastolic = Pressure.millimetersOfMercury(80.0),
            bodyPosition = BloodPressureRecord.BODY_POSITION_SITTING_DOWN,
            measurementLocation = BloodPressureRecord.MEASUREMENT_LOCATION_LEFT_UPPER_ARM,
        ).toRecordData()!!
        assertThat(bp.numbers).containsExactly(
            "systolic_mmhg",
            120.0,
            "diastolic_mmhg",
            80.0,
            "body_position",
            BloodPressureRecord.BODY_POSITION_SITTING_DOWN.toDouble(),
            "measurement_location",
            BloodPressureRecord.MEASUREMENT_LOCATION_LEFT_UPPER_ARM.toDouble(),
        )
    }

    @Test
    fun `nutrition keeps its fields and name, in grams and kcal`() {
        val meal = NutritionRecord(
            startTime = t0,
            startZoneOffset = offset,
            endTime = t0.plusSeconds(600),
            endZoneOffset = offset,
            metadata = Metadata.manualEntryWithId("m"),
            protein = Mass.grams(30.0),
            energy = 650.kilocalories,
            name = "Lunch",
            mealType = 2,
        ).toRecordData()!!
        assertThat(meal.numbers).containsExactly("protein_g", 30.0, "energy_kcal", 650.0, "meal_type", 2.0)
        assertThat(meal.texts).containsExactly("name", "Lunch")
        assertThat(meal.numbers.keys - "meal_type").containsNoneIn(listOf("sugar_g")) // missing fields stay out
    }

    /** HCD-08 (H1): a long series is four numbers, not a row per sample. */
    @Test
    fun `a heart-rate series of an hour is stored as its summary only`() {
        val samples = (0 until 3600).map { HeartRateRecord.Sample(t0.plusSeconds(it.toLong()), 100L + it % 50) }
        val hr = HeartRateRecord(t0, offset, t0.plusSeconds(3600), offset, samples, Metadata.manualEntryWithId("hr"))
            .toRecordData()!!
        assertThat(hr.numbers.keys).containsExactly("bpm_avg", "bpm_min", "bpm_max", "sample_count")
        assertThat(hr.numbers["bpm_min"]).isEqualTo(100.0)
        assertThat(hr.numbers["bpm_max"]).isEqualTo(149.0)
        assertThat(hr.numbers["sample_count"]).isEqualTo(3600.0)
        assertThat(seriesSummary("x", emptyList())).isEmpty()
    }

    @Test
    fun `cycle records map to their sensitive types`() {
        val flow = MenstruationFlowRecord(
            t0,
            offset,
            Metadata.manualEntryWithId("f"),
            MenstruationFlowRecord.FLOW_HEAVY,
        )
            .toRecordData()!!
        assertThat(flow.type).isEqualTo(HealthDataType.MENSTRUATION_FLOW)
        assertThat(flow.numbers).containsExactly("flow", MenstruationFlowRecord.FLOW_HEAVY.toDouble())
    }

    @Test
    fun `a night keeps its stages as recorded`() {
        val night = SleepSessionRecord(
            startTime = t0,
            startZoneOffset = offset,
            endTime = t0.plusSeconds(7200),
            endZoneOffset = ZoneOffset.ofHours(2),
            metadata = Metadata.manualEntryWithId("n"),
            stages = listOf(
                SleepSessionRecord.Stage(t0, t0.plusSeconds(3600), SleepSessionRecord.STAGE_TYPE_DEEP),
                SleepSessionRecord.Stage(
                    t0.plusSeconds(3600),
                    t0.plusSeconds(7200),
                    SleepSessionRecord.STAGE_TYPE_AWAKE,
                ),
            ),
        ).toHealthSleep()
        assertThat(night.endZoneOffsetSeconds).isEqualTo(7200)
        val stages = night.stages.map { it.stage }
        assertThat(stages).containsExactly(SleepSessionRecord.STAGE_TYPE_DEEP, SleepSessionRecord.STAGE_TYPE_AWAKE)
            .inOrder()
    }

    @Test
    fun `every exercise type gets a key and the tracked four keep theirs`() {
        assertThat(exerciseTypeKey(ExerciseSessionRecord.EXERCISE_TYPE_WALKING)).isEqualTo("walking")
        assertThat(
            exerciseTypeKey(ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY),
        ).isEqualTo("biking_stationary")
        assertThat(exerciseTypeKey(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING)).isEqualTo("running")
        val pool = ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL
        assertThat(exerciseTypeKey(pool)).isEqualTo("swimming_pool")
        assertThat(exerciseTypeKey(999)).isEqualTo("exercise_999")
        assertThat(activityTypeOf(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING)).isNull()
        assertThat(EXERCISE_TYPE_KEYS.values).containsNoDuplicates()
        // Every constant of this client version has its key.
        val constants = ExerciseSessionRecord::class.java.fields
            .filter { it.name.startsWith("EXERCISE_TYPE_") && it.type == Int::class.javaPrimitiveType }
            .associate { it.getInt(null) to it.name.removePrefix("EXERCISE_TYPE_").lowercase() }
        assertThat(EXERCISE_TYPE_KEYS).containsExactlyEntriesIn(constants)
    }

    @Test
    fun `planned exercise blocks become JSON`() {
        val json = plannedBlocksJson(
            listOf(
                PlannedExerciseBlock(
                    repetitions = 2,
                    steps = listOf(
                        PlannedExerciseStep(
                            exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
                            exercisePhase = PlannedExerciseStep.EXERCISE_PHASE_ACTIVE,
                            completionGoal = ExerciseCompletionGoal.DistanceGoal(Length.meters(400.0)),
                            performanceTargets = listOf(ExercisePerformanceTarget.HeartRateTarget(140.0, 160.0)),
                            description = """Fast "400"""",
                        ),
                    ),
                    description = null,
                ),
            ),
        )
        val phase = PlannedExerciseStep.EXERCISE_PHASE_ACTIVE
        assertThat(json).isEqualTo(
            """[{"repetitions":2,"description":null,"steps":[{"exercise_type":56,"phase":$phase,""" +
                """"goal":{"kind":"distance","m":400.0},""" +
                """"targets":[{"kind":"heart_rate","min":140.0,"max":160.0}],""" +
                """"description":"Fast \"400\""}]}]""",
        )
        assertThat(jsonString("a\nb\u0001")).isEqualTo(""""a\nb\u0001"""")
    }
}
