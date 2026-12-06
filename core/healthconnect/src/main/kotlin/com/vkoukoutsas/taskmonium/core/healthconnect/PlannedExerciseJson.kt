package com.vkoukoutsas.taskmonium.core.healthconnect

import androidx.health.connect.client.records.ExerciseCompletionGoal
import androidx.health.connect.client.records.ExercisePerformanceTarget
import androidx.health.connect.client.records.PlannedExerciseBlock

/** Planned exercise blocks as JSON (the only nested data kept, in `payload`). Units: m, ms, kcal, kg, m/s, W. */
internal fun plannedBlocksJson(blocks: List<PlannedExerciseBlock>): String = json(
    blocks.map { b ->
        jsonObject(
            "repetitions" to b.repetitions,
            "description" to b.description,
            "steps" to b.steps.map { s ->
                jsonObject(
                    "exercise_type" to s.exerciseType,
                    "phase" to s.exercisePhase,
                    "goal" to goalJson(s.completionGoal),
                    "targets" to s.performanceTargets.map(::targetJson),
                    "description" to s.description,
                )
            },
        )
    },
)

private fun goalJson(goal: ExerciseCompletionGoal): Map<String, Any?> = when (goal) {
    is ExerciseCompletionGoal.DistanceGoal -> jsonObject("kind" to "distance", "m" to goal.distance.inMeters)

    is ExerciseCompletionGoal.DurationGoal -> jsonObject("kind" to "duration", "ms" to goal.duration.toMillis())

    is ExerciseCompletionGoal.DistanceAndDurationGoal -> jsonObject(
        "kind" to "distance_and_duration",
        "m" to goal.distance.inMeters,
        "ms" to goal.duration.toMillis(),
    )

    is ExerciseCompletionGoal.RepetitionsGoal -> jsonObject("kind" to "repetitions", "count" to goal.repetitions)

    is ExerciseCompletionGoal.StepsGoal -> jsonObject("kind" to "steps", "count" to goal.steps)

    is ExerciseCompletionGoal.ActiveCaloriesBurnedGoal ->
        jsonObject("kind" to "active_calories", "kcal" to goal.activeCalories.inKilocalories)

    is ExerciseCompletionGoal.TotalCaloriesBurnedGoal ->
        jsonObject("kind" to "total_calories", "kcal" to goal.totalCalories.inKilocalories)

    is ExerciseCompletionGoal.ManualCompletion -> jsonObject("kind" to "manual")

    else -> jsonObject("kind" to "unknown")
}

private fun targetJson(target: ExercisePerformanceTarget): Map<String, Any?> = when (target) {
    is ExercisePerformanceTarget.HeartRateTarget ->
        jsonObject("kind" to "heart_rate", "min" to target.minHeartRate, "max" to target.maxHeartRate)

    is ExercisePerformanceTarget.CadenceTarget ->
        jsonObject("kind" to "cadence", "min" to target.minCadence, "max" to target.maxCadence)

    is ExercisePerformanceTarget.SpeedTarget -> jsonObject(
        "kind" to "speed",
        "min" to target.minSpeed.inMetersPerSecond,
        "max" to target.maxSpeed.inMetersPerSecond,
    )

    is ExercisePerformanceTarget.PowerTarget ->
        jsonObject("kind" to "power", "min" to target.minPower.inWatts, "max" to target.maxPower.inWatts)

    is ExercisePerformanceTarget.WeightTarget -> jsonObject("kind" to "weight", "kg" to target.mass.inKilograms)

    is ExercisePerformanceTarget.RateOfPerceivedExertionTarget -> jsonObject("kind" to "rpe", "value" to target.rpe)

    is ExercisePerformanceTarget.AmrapTarget -> jsonObject("kind" to "amrap")

    else -> jsonObject("kind" to "unknown")
}

/** Keys in the given order (a LinkedHashMap), so the JSON is stable. */
private fun jsonObject(vararg fields: Pair<String, Any?>): Map<String, Any?> = linkedMapOf(*fields)

/** Minimal JSON writer for maps, lists, strings, numbers and null (no org.json: it is a stub in JVM tests). */
internal fun json(value: Any?): String = when (value) {
    null -> "null"
    is String -> jsonString(value)
    is Number, is Boolean -> value.toString()
    is Map<*, *> -> value.entries.joinToString(",", "{", "}") { (k, v) -> jsonString(k.toString()) + ":" + json(v) }
    is List<*> -> value.joinToString(",", "[", "]") { json(it) }
    else -> jsonString(value.toString())
}

private const val QUOTE = '"'
private const val BACKSLASH = '\\'

/** A JSON string literal. */
internal fun jsonString(value: String): String {
    val out = StringBuilder().append(QUOTE)
    value.forEach { c ->
        when {
            c == QUOTE || c == BACKSLASH -> out.append(BACKSLASH).append(c)
            c == '\n' -> out.append(BACKSLASH).append('n')
            c == '\r' -> out.append(BACKSLASH).append('r')
            c == '\t' -> out.append(BACKSLASH).append('t')
            c < ' ' -> out.append(BACKSLASH).append('u').append(c.code.toString(HEX).padStart(UNICODE_DIGITS, '0'))
            else -> out.append(c)
        }
    }
    return out.append(QUOTE).toString()
}

private const val HEX = 16
private const val UNICODE_DIGITS = 4
