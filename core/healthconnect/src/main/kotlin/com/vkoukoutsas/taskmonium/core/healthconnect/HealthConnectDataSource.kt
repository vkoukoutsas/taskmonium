package com.vkoukoutsas.taskmonium.core.healthconnect

import android.content.Context
import android.content.pm.PackageManager
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.feature.ExperimentalMindfulnessSessionApi
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseRouteResult
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.common.log.AppLog
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.model.HourlyMetrics
import com.vkoukoutsas.taskmonium.core.model.SessionValueKeys
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.reflect.KClass

/**
 * Health Connect behind [HealthDataSource] and [HealthConnectStatus]. Every call goes through [read], which maps
 * failures (missing permission, rate limit, unavailable) to a [HealthRead] instead of throwing.
 */
@Suppress("TooManyFunctions") // one function per Health Connect call behind the two interfaces
@Singleton
internal class HealthConnectDataSource internal constructor(
    @Dispatcher(AppDispatchers.IO) private val ioDispatcher: CoroutineDispatcher,
    private val timeSource: TimeSource,
    private val sdkStatusProvider: () -> Int,
    private val clientFactory: () -> HealthConnectClient,
    private val declaredPermissionsProvider: () -> Set<String>,
    private val sdkInt: Int = android.os.Build.VERSION.SDK_INT,
) : HealthDataSource,
    HealthConnectStatus {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        @Dispatcher(AppDispatchers.IO) ioDispatcher: CoroutineDispatcher,
        timeSource: TimeSource,
    ) : this(
        ioDispatcher = ioDispatcher,
        timeSource = timeSource,
        sdkStatusProvider = { HealthConnectClient.getSdkStatus(context) },
        clientFactory = { HealthConnectClient.getOrCreate(context) },
        declaredPermissionsProvider = { readDeclaredPermissions(context) },
    )

    // Re-checked on each access so installing or updating Health Connect works without killing the app process.
    private val client: HealthConnectClient?
        get() = if (availability() == HealthAvailability.AVAILABLE) clientFactory() else null

    override fun availability(): HealthAvailability = when (sdkStatusProvider()) {
        HealthConnectClient.SDK_AVAILABLE -> HealthAvailability.AVAILABLE
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthAvailability.UPDATE_REQUIRED
        else -> if (isProviderMissing()) HealthAvailability.NOT_INSTALLED else HealthAvailability.UNSUPPORTED
    }

    /** Android 12–13 can install Health Connect; from Android 14 it is part of the system or not offered at all. */
    private fun isProviderMissing(): Boolean = sdkInt < ANDROID_14

    override suspend fun permissions(): HealthPermissionState {
        val hc = client ?: return HealthPermissionState.NONE
        val granted = (read("permissions") { hc.permissionController.getGrantedPermissions() } as? HealthRead.Ok)
            ?.value
        return if (granted == null) HealthPermissionState.NONE else permissionState(hc, granted)
    }

    private fun permissionState(hc: HealthConnectClient, granted: Set<String>): HealthPermissionState {
        val features = hc.features
        fun available(feature: Int) =
            features.getFeatureStatus(feature) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

        // HCD-05: a type behind a feature this Health Connect lacks is skipped, not failed.
        val supported = HealthDataType.entries.filter { type -> FEATURE_OF[type]?.let(::available) ?: true }
        val declared = declaredPermissions
        return HealthPermissionState(
            steps = HealthPermission.getReadPermission(StepsRecord::class) in granted,
            exercise = HealthPermission.getReadPermission(ExerciseSessionRecord::class) in granted,
            history = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in granted,
            background = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in granted,
            historyAvailable = available(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY),
            backgroundAvailable = available(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND),
            otherTypes = supported
                .filter { it != HealthDataType.STEPS && it != HealthDataType.EXERCISE }
                .filterTo(HashSet()) { it.readPermission() in granted },
            offered = supported.filterTo(LinkedHashSet()) { it.readPermission() in declared },
            routes = HealthPermissionNames.READ_EXERCISE_ROUTES in granted,
            routesOffered = HealthPermissionNames.READ_EXERCISE_ROUTES in declared,
        )
    }

    override fun declaredTypes(): Set<HealthDataType> =
        HealthDataType.entries.filterTo(LinkedHashSet()) { it.readPermission() in declaredPermissions }

    override fun routesDeclared(): Boolean = HealthPermissionNames.READ_EXERCISE_ROUTES in declaredPermissions

    /** HCD-12 / H6: the permissions in this build's merged manifest (they don't change while the app runs). */
    private val declaredPermissions: Set<String> by lazy { declaredPermissionsProvider() }

    override suspend fun revokeAll() {
        client?.let { hc -> read { hc.permissionController.revokeAllPermissions() } }
    }

    override suspend fun hourly(type: HealthDataType, fromMillis: Long, toMillis: Long): HealthRead<List<HourValue>> =
        read("hourly ${type.key}") {
            val metrics = HourlyMetrics.of(type).associate { it.key to HealthAggregates.HOURLY.getValue(it.key) }
            // Nutrition has 42 totals: asked for in groups, so one request stays small.
            metrics.entries.chunked(METRICS_PER_REQUEST).flatMap { group ->
                val keys = group.associate { it.key to it.value }
                requireClient().aggregateGroupByDuration(
                    AggregateGroupByDurationRequest(
                        metrics = keys.values.toSet(),
                        timeRangeFilter = between(fromMillis, toMillis),
                        timeRangeSlicer = Duration.ofHours(1),
                    ),
                ).flatMap { slice ->
                    val start = slice.startTime.toEpochMilli()
                    HealthAggregates.valuesOf(slice.result, keys).map { (key, value) -> HourValue(key, start, value) }
                }
            }
        }

    override suspend fun sessions(fromMillis: Long, toMillis: Long): HealthRead<List<HealthSession>> =
        read("sessions") {
            readAll(ExerciseSessionRecord::class, fromMillis, toMillis).map { it.toHealthSession() }
        }

    override suspend fun sessionValues(
        session: HealthSession,
        readable: Set<HealthDataType>,
    ): HealthRead<Map<String, Double>> = read("session values") {
        if (session.endMillis <= session.startMillis) return@read emptyMap()
        val keys = HealthAggregates.SESSION.filterKeys { it in SessionValueKeys.readableKeys(readable) }
        if (keys.isEmpty()) return@read emptyMap()
        val result = requireClient().aggregate(
            AggregateRequest(
                metrics = keys.values.toSet(),
                timeRangeFilter = between(session.startMillis, session.endMillis),
                dataOriginFilter = setOf(DataOrigin(session.sourcePackage)),
            ),
        )
        HealthAggregates.valuesOf(result, keys)
    }

    override suspend fun records(
        type: HealthDataType,
        fromMillis: Long,
        toMillis: Long,
    ): HealthRead<List<HealthRecordData>> = read("records ${type.key}") {
        readAll(type.recordClass(), fromMillis, toMillis).mapNotNull { it.toRecordData() }
    }

    override suspend fun sleep(fromMillis: Long, toMillis: Long): HealthRead<List<HealthSleep>> = read("sleep") {
        readAll(SleepSessionRecord::class, fromMillis, toMillis).map { it.toHealthSleep() }
    }

    /** Every record of [recordType] in the range, all pages. */
    private suspend fun <T : Record> readAll(recordType: KClass<T>, fromMillis: Long, toMillis: Long): List<T> =
        buildList {
            var pageToken: String? = null
            do {
                val response = requireClient().readRecords(
                    ReadRecordsRequest(
                        recordType = recordType,
                        timeRangeFilter = between(fromMillis, toMillis),
                        pageSize = PAGE_SIZE,
                        pageToken = pageToken,
                    ),
                )
                addAll(response.records)
                pageToken = response.pageToken
            } while (pageToken != null)
        }

    override suspend fun oldestRecordMillis(type: HealthDataType): HealthRead<Long?> = read("oldest ${type.key}") {
        requireClient().readRecords(
            ReadRecordsRequest(
                recordType = type.recordClass(),
                timeRangeFilter = TimeRangeFilter.before(Instant.ofEpochMilli(timeSource.nowMillis())),
                ascendingOrder = true,
                pageSize = 1,
            ),
        ).records.firstOrNull()?.startMillis()
    }

    override suspend fun changesToken(types: Set<HealthDataType>): HealthRead<String> = read("changes token") {
        requireClient().getChangesToken(ChangesTokenRequest(recordTypes = types.map { it.recordClass() }.toSet()))
    }

    override suspend fun changes(token: String): HealthRead<HealthChanges> = read("changes") {
        val earliest = mutableMapOf<HealthDataType, Long>()
        val deleted = mutableSetOf<String>()
        var next: String = token
        var pages = 0
        while (true) {
            val response = requireClient().getChanges(next)
            if (response.changesTokenExpired) {
                return@read HealthChanges(emptyMap(), emptySet(), nextToken = null, tokenExpired = true)
            }
            response.changes.forEach { change ->
                when (change) {
                    is UpsertionChange -> {
                        val type = typeOfRecordClass(change.record::class)
                        val start = change.record.startMillis()
                        if (type != null && start != null) earliest.merge(type, start, ::minOf)
                    }

                    is DeletionChange -> deleted += change.recordId
                }
            }
            next = response.nextChangesToken
            pages++
            // A long list is read over several runs: the token of the last page read resumes there.
            if (!response.hasMore || pages >= MAX_CHANGE_PAGES) break
        }
        HealthChanges(earliest, deleted, nextToken = next, tokenExpired = false)
    }

    private fun requireClient(): HealthConnectClient = client ?: throw HealthConnectUnavailable()

    /**
     * Runs a Health Connect call on IO and maps its failures. Cancellation is never swallowed. An unexpected failure
     * is logged (on this phone only) with [what] was read: diagnostics keep class names only.
     */
    // Any client failure must become a result, never a crash; the mapped result is what callers need.
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private suspend fun <T> read(what: String = "", block: suspend () -> T): HealthRead<T> = withContext(ioDispatcher) {
        try {
            HealthRead.Ok(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: HealthConnectUnavailable) {
            HealthRead.Unavailable
        } catch (e: SecurityException) {
            HealthRead.NoPermission
        } catch (e: Exception) {
            if (e.isRateLimit()) {
                HealthRead.RateLimited
            } else {
                // REV-15: release builds log warnings to logcat; log class names only, never raw Throwable messages.
                val context = if (what.isNotEmpty()) " ($what)" else ""
                AppLog.w(TAG, "Health Connect read failed$context: ${errorSummary(e)}")
                HealthRead.Failed(e)
            }
        }
    }

    private class HealthConnectUnavailable : IllegalStateException("Health Connect is not available")

    private companion object {
        const val TAG = "HealthConnect"
        const val PAGE_SIZE = 1000
        const val METRICS_PER_REQUEST = 12
        const val MAX_CHANGE_PAGES = 20
        const val ANDROID_14 = 34
        const val ANDROID_13 = 33
        const val MAX_LOG_CAUSES = 4

        fun errorSummary(error: Throwable): String =
            generateSequence(error) { it.cause.takeIf { cause -> cause !== it } }
                .take(MAX_LOG_CAUSES)
                .joinToString(" <- ") { it.javaClass.name }

        fun between(fromMillis: Long, toMillis: Long): TimeRangeFilter =
            TimeRangeFilter.between(Instant.ofEpochMilli(fromMillis), Instant.ofEpochMilli(toMillis))

        fun readDeclaredPermissions(context: Context): Set<String> {
            val info = if (android.os.Build.VERSION.SDK_INT >= ANDROID_13) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
                )
            } else {
                @Suppress("DEPRECATION") // the flags overload is API 33+
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            }
            return info.requestedPermissions.orEmpty().toSet()
        }

        /** Health Connect reports an exceeded quota as an exception whose message names the rate limit. */
        fun Throwable.isRateLimit(): Boolean = generateSequence(this) { it.cause }.any {
            it.message?.contains("rate limit", ignoreCase = true) == true ||
                it.message?.contains("quota", ignoreCase = true) == true
        }

        /** Types behind a Health Connect feature flag; left out of the readable types when the feature is missing. */
        @OptIn(ExperimentalMindfulnessSessionApi::class)
        val FEATURE_OF: Map<HealthDataType, Int> = mapOf(
            HealthDataType.SKIN_TEMPERATURE to HealthConnectFeatures.FEATURE_SKIN_TEMPERATURE,
            HealthDataType.PLANNED_EXERCISE to HealthConnectFeatures.FEATURE_PLANNED_EXERCISE,
            HealthDataType.MINDFULNESS to HealthConnectFeatures.FEATURE_MINDFULNESS_SESSION,
        )
    }
}

/** HCD-07/10: every exercise type, with segments, laps and (when readable) the route. */
internal fun ExerciseSessionRecord.toHealthSession(): HealthSession {
    val start = startTime.toEpochMilli()
    val end = endTime.toEpochMilli()
    val paused = segments
        .filter { it.segmentType == ExerciseSegment.EXERCISE_SEGMENT_TYPE_PAUSE }
        .sumOf { Duration.between(it.startTime, it.endTime).toMillis() }
    val route = (exerciseRouteResult as? ExerciseRouteResult.Data)?.exerciseRoute?.route?.map {
        HealthRoutePoint(
            timeMillis = it.time.toEpochMilli(),
            latitude = it.latitude,
            longitude = it.longitude,
            altitudeMeters = it.altitude?.inMeters,
            horizontalAccuracyMeters = it.horizontalAccuracy?.inMeters,
            verticalAccuracyMeters = it.verticalAccuracy?.inMeters,
        )
    }
    return HealthSession(
        id = metadata.id,
        startMillis = start,
        endMillis = end,
        zoneOffsetSeconds = startZoneOffset?.totalSeconds,
        hcType = exerciseType,
        activityKey = exerciseTypeKey(exerciseType),
        title = title,
        sourcePackage = metadata.dataOrigin.packageName,
        recordingMethod = metadata.recordingMethod,
        activeMillis = (end - start - paused).coerceAtLeast(0),
        lastModifiedMillis = metadata.lastModifiedTime.toEpochMilli(),
        endZoneOffsetSeconds = endZoneOffset?.totalSeconds,
        notes = notes,
        deviceType = metadata.device?.type,
        hasRoute = exerciseRouteResult !is ExerciseRouteResult.NoData,
        plannedSessionId = plannedExerciseSessionId,
        segments = segments.map {
            HealthSegment(it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.segmentType, it.repetitions)
        },
        laps = laps.map { HealthLap(it.startTime.toEpochMilli(), it.endTime.toEpochMilli(), it.length?.inMeters) },
        route = route,
    )
}
