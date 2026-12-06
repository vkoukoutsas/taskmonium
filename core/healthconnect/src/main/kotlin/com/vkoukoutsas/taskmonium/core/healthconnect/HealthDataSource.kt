package com.vkoukoutsas.taskmonium.core.healthconnect

import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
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

/** An exercise session as read from Health Connect, before it is stored. */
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
    val endZoneOffsetSeconds: Int? = null,
    val notes: String? = null,
    /** Health Connect's Device.TYPE_*; null when the record names no device. */
    val deviceType: Int? = null,
    /** Health Connect holds a route for it (readable or behind consent). */
    val hasRoute: Boolean = false,
    val plannedSessionId: String? = null,
)

/**
 * HCD-03: what changed in Health Connect since a changes token. [earliestChange] is, per type, the start of the oldest
 * record added or edited; [deletedIds] are deleted records (HCD-13 marks them). When [tokenExpired] the changes are
 * unknown and the caller falls back to its normal window and takes a new token.
 */
data class HealthChanges(
    val earliestChange: Map<HealthDataType, Long>,
    val deletedIds: Set<String>,
    val nextToken: String?,
    val tokenExpired: Boolean,
)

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

    /** Start of the oldest record of [type] Health Connect lets this app read; null when there is none. */
    suspend fun oldestRecordMillis(type: HealthDataType): HealthRead<Long?>

    /** HCD-03: a changes token for [types], taken before reading so nothing written meanwhile is missed. */
    suspend fun changesToken(types: Set<HealthDataType>): HealthRead<String>

    /** HCD-03: every change since [token], all pages read. */
    suspend fun changes(token: String): HealthRead<HealthChanges>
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

    /** The data permissions requested today: steps and exercise sessions (every other type with HCD-12/14). */
    val DATA: Set<String> = setOf(READ_STEPS, READ_EXERCISE)

    /** HCD-02: the read permission of each catalog type, for HCD-12's grouped request. */
    fun of(type: HealthDataType): String = type.readPermission()
}
