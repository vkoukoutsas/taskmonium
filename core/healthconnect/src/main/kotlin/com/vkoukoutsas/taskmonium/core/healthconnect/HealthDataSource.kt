package com.vkoukoutsas.taskmonium.core.healthconnect

import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.model.HourlyMetrics
import com.vkoukoutsas.taskmonium.core.model.SessionValueKeys
import com.vkoukoutsas.taskmonium.core.model.SleepStage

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

/** An exercise session as read from Health Connect, before it is stored. HCD-07: every exercise type. */
data class HealthSession(
    val id: String,
    val startMillis: Long,
    val endMillis: Long,
    val zoneOffsetSeconds: Int?,
    /** Raw Health Connect exercise type. */
    val hcType: Int,
    /** Stored activity key: [ActivityType.key] for the tracked types, else [exerciseTypeKey] of [hcType]. */
    val activityKey: String,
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
    val segments: List<HealthSegment> = emptyList(),
    val laps: List<HealthLap> = emptyList(),
    /** HCD-10: the route when this app may read it; null without one or without consent. */
    val route: List<HealthRoutePoint>? = null,
) {
    /** The tracked type, or null for the types the Fitness tab doesn't show (yet). */
    val type: ActivityType? get() = ActivityType.fromKey(activityKey)
}

data class HealthSegment(val startMillis: Long, val endMillis: Long, val segmentType: Int, val repetitions: Int)

data class HealthLap(val startMillis: Long, val endMillis: Long, val lengthMeters: Double?)

data class HealthRoutePoint(
    val timeMillis: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val horizontalAccuracyMeters: Double?,
    val verticalAccuracyMeters: Double?,
)

/** HCD-04: one hour of an hourly metric ([com.vkoukoutsas.taskmonium.core.model.HourlyMetric.key]). */
data class HourValue(val key: String, val startMillis: Long, val value: Double)

/**
 * HCD-05/08/09: one Health Connect record as stored in `health_records` (or `sensitive_records`): its fields as
 * [numbers] (fixed units; enums as their Health Connect int) and [texts]. A series record carries only its
 * avg/min/max/count (H1); [payload] is JSON for nested data (planned exercise).
 */
data class HealthRecordData(
    val id: String,
    val type: HealthDataType,
    val startMillis: Long,
    val endMillis: Long,
    val startZoneOffsetSeconds: Int?,
    val endZoneOffsetSeconds: Int?,
    val sourcePackage: String,
    val recordingMethod: Int?,
    val deviceType: Int?,
    val lastModifiedMillis: Long,
    val numbers: Map<String, Double> = emptyMap(),
    val texts: Map<String, String> = emptyMap(),
    val title: String? = null,
    val notes: String? = null,
    val payload: String? = null,
)

/** HCD-06: a night (or nap) with its stages as recorded. */
data class HealthSleep(
    val id: String,
    val startMillis: Long,
    val endMillis: Long,
    val startZoneOffsetSeconds: Int?,
    val endZoneOffsetSeconds: Int?,
    val title: String?,
    val notes: String?,
    val sourcePackage: String,
    val recordingMethod: Int?,
    val deviceType: Int?,
    val lastModifiedMillis: Long,
    val stages: List<SleepStage>,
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
    /**
     * HCD-04: the hourly metrics of [type] ([HourlyMetrics.of]) for `[fromMillis, toMillis)` (hour slices from
     * [fromMillis]), from the aggregate API; only hours with data.
     */
    suspend fun hourly(type: HealthDataType, fromMillis: Long, toMillis: Long): HealthRead<List<HourValue>>

    /** Exercise sessions of every type overlapping `[fromMillis, toMillis)`, all pages read (HCD-07). */
    suspend fun sessions(fromMillis: Long, toMillis: Long): HealthRead<List<HealthSession>>

    /**
     * HCD-07: values during [session] from the session's own app only (steps, distance, calories, heart rate…), keyed
     * like [SessionValueKeys]; only the metrics of [readable] types are asked for. A missing key = none recorded.
     */
    suspend fun sessionValues(session: HealthSession, readable: Set<HealthDataType>): HealthRead<Map<String, Double>>

    /** HCD-05/08/09: records of [type] starting in `[fromMillis, toMillis)`, all pages read. */
    suspend fun records(type: HealthDataType, fromMillis: Long, toMillis: Long): HealthRead<List<HealthRecordData>>

    /** HCD-06: sleep sessions overlapping `[fromMillis, toMillis)`, all pages read. */
    suspend fun sleep(fromMillis: Long, toMillis: Long): HealthRead<List<HealthSleep>>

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

    /**
     * HCD-12 / H6: the types whose read permission this build's merged manifest declares (release: the shipped
     * features' types; the owner's debug build: all). Works without Health Connect.
     */
    fun declaredTypes(): Set<HealthDataType>

    /** HCD-10 / H6: this build declares the permission to read every exercise route. */
    fun routesDeclared(): Boolean
}

/** Permission strings, for the request dialog (FIT-02). Plain strings so callers need no Health Connect types. */
object HealthPermissionNames {
    const val READ_STEPS = "android.permission.health.READ_STEPS"
    const val READ_EXERCISE = "android.permission.health.READ_EXERCISE"
    const val READ_HISTORY = "android.permission.health.READ_HEALTH_DATA_HISTORY"
    const val READ_IN_BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

    /** HCD-10: read every exercise route (the client library has only the write constant). */
    const val READ_EXERCISE_ROUTES = "android.permission.health.READ_EXERCISE_ROUTES"

    /** HCD-02: the read permission of each catalog type, for HCD-12's grouped request. */
    fun of(type: HealthDataType): String = type.readPermission()

    /**
     * HCD-12: what the permission dialog asks for: every offered type (several types can share one permission),
     * routes when offered, and history / background when this Health Connect has them.
     */
    fun toRequest(state: HealthPermissionState): Set<String> = buildSet {
        state.offered.sortedBy { it.priority }.mapTo(this) { of(it) }
        if (state.routesOffered) add(READ_EXERCISE_ROUTES)
        if (state.historyAvailable) add(READ_HISTORY)
        if (state.backgroundAvailable) add(READ_IN_BACKGROUND)
    }
}
