package com.vkoukoutsas.taskmonium.core.healthconnect

import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState

/** A Health Connect read: a value, or why there is none. A failure is never turned into "no data" or zero. */
sealed interface HealthRead<out T> {
    data class Ok<T>(val value: T) : HealthRead<T>

    /** A needed permission is missing or was revoked (also: background read without the background permission). */
    data object NoPermission : HealthRead<Nothing>

    /** Health Connect asked to slow down; try again later. */
    data object RateLimited : HealthRead<Nothing>

    /** Health Connect isn't available (not installed, needs an update, unsupported). */
    data object Unavailable : HealthRead<Nothing>

    data class Failed(val cause: Throwable) : HealthRead<Nothing>
}

/** A walk, hike or ride as read from Health Connect, before it is stored. */
data class HealthSession(
    val id: String,
    val startMillis: Long,
    val endMillis: Long,
    val zoneOffsetSeconds: Int?,
    /** Raw Health Connect exercise type. */
    val hcType: Int,
    val type: ActivityType,
    val title: String?,
    val sourcePackage: String,
    val recordingMethod: Int?,
    /** Duration minus pause segments. */
    val activeMillis: Long,
    val lastModifiedMillis: Long,
)

/** What kind of data [HealthDataSource.oldestRecordMillis] looks at. */
enum class HealthRecordKind { STEPS, EXERCISE }

/**
 * FIT-01: read-only access to Health Connect data. Implemented over the Health Connect client; tests use fakes.
 * Steps are always read through the aggregate API, which removes the overlap between phone and watch.
 */
interface HealthDataSource {
    /** Hourly step totals for `[fromMillis, toMillis)` (hour slices from [fromMillis]); only hours with data. */
    suspend fun hourlySteps(fromMillis: Long, toMillis: Long): HealthRead<List<FitnessHour>>

    /** Tracked sessions ([types]) overlapping `[fromMillis, toMillis)`, all pages read. Other types are dropped. */
    suspend fun sessions(fromMillis: Long, toMillis: Long, types: Set<ActivityType>): HealthRead<List<HealthSession>>

    /** Steps during [session], counted from the session's own app only; null when that app recorded none. */
    suspend fun stepsDuring(session: HealthSession): HealthRead<Long?>

    /** Start of the oldest record of [kind] Health Connect lets this app read; null when there is none. */
    suspend fun oldestRecordMillis(kind: HealthRecordKind): HealthRead<Long?>
}

/** FIT-01 / FIT-02: is Health Connect here, and what did the user allow. */
interface HealthConnectStatus {
    fun availability(): HealthAvailability

    /** Granted permissions; [HealthPermissionState.NONE] when Health Connect isn't available. */
    suspend fun permissions(): HealthPermissionState

    /** Revoke every Health Connect permission of this app (Settings → Disconnect). Imported data is kept. */
    suspend fun revokeAll()
}

/** Permission strings, for the request dialog (FIT-02). Plain strings so callers need no Health Connect types. */
object HealthPermissionNames {
    const val READ_STEPS = "android.permission.health.READ_STEPS"
    const val READ_EXERCISE = "android.permission.health.READ_EXERCISE"
    const val READ_HISTORY = "android.permission.health.READ_HEALTH_DATA_HISTORY"
    const val READ_IN_BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

    /** The data permissions: steps and exercise sessions. */
    val DATA: Set<String> = setOf(READ_STEPS, READ_EXERCISE)
}
