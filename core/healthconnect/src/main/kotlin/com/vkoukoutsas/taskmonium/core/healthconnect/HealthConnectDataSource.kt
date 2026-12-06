package com.vkoukoutsas.taskmonium.core.healthconnect

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseRouteResult
import androidx.health.connect.client.records.ExerciseSegment
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Health Connect behind [HealthDataSource] and [HealthConnectStatus]. Every call goes through [read], which maps
 * failures (missing permission, rate limit, unavailable) to a [HealthRead] instead of throwing.
 */
@Suppress("TooManyFunctions") // one function per Health Connect call behind the two interfaces
@Singleton
internal class HealthConnectDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
    @Dispatcher(AppDispatchers.IO) private val ioDispatcher: CoroutineDispatcher,
) : HealthDataSource,
    HealthConnectStatus {

    private val client: HealthConnectClient? by lazy {
        if (availability() == HealthAvailability.AVAILABLE) HealthConnectClient.getOrCreate(context) else null
    }

    override fun availability(): HealthAvailability = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> HealthAvailability.AVAILABLE
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthAvailability.UPDATE_REQUIRED
        else -> if (isProviderMissing()) HealthAvailability.NOT_INSTALLED else HealthAvailability.UNSUPPORTED
    }

    /** Android 12–13 can install Health Connect; from Android 14 it is part of the system or not offered at all. */
    private fun isProviderMissing(): Boolean = android.os.Build.VERSION.SDK_INT < ANDROID_14

    override suspend fun permissions(): HealthPermissionState {
        val hc = client
        val granted = hc?.let { (read { it.permissionController.getGrantedPermissions() } as? HealthRead.Ok)?.value }
        return if (hc == null || granted == null) HealthPermissionState.NONE else permissionState(hc, granted)
    }

    private fun permissionState(hc: HealthConnectClient, granted: Set<String>): HealthPermissionState {
        val features = hc.features
        val historyAvailable = features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) ==
            HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        val backgroundAvailable =
            features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) ==
                HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        return HealthPermissionState(
            steps = HealthPermission.getReadPermission(StepsRecord::class) in granted,
            exercise = HealthPermission.getReadPermission(ExerciseSessionRecord::class) in granted,
            history = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in granted,
            background = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in granted,
            historyAvailable = historyAvailable,
            backgroundAvailable = backgroundAvailable,
            otherTypes = HealthDataType.entries
                .filter { it != HealthDataType.STEPS && it != HealthDataType.EXERCISE }
                .filterTo(HashSet()) { it.readPermission() in granted },
        )
    }

    override suspend fun revokeAll() {
        client?.let { hc -> read { hc.permissionController.revokeAllPermissions() } }
    }

    override suspend fun hourlySteps(fromMillis: Long, toMillis: Long): HealthRead<List<FitnessHour>> = read {
        requireClient().aggregateGroupByDuration(
            AggregateGroupByDurationRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = between(fromMillis, toMillis),
                timeRangeSlicer = Duration.ofHours(1),
            ),
        ).mapNotNull { group ->
            group.result[StepsRecord.COUNT_TOTAL]?.let { steps ->
                FitnessHour(FitnessMetric.STEPS, group.startTime.toEpochMilli(), steps.toDouble())
            }
        }
    }

    override suspend fun sessions(
        fromMillis: Long,
        toMillis: Long,
        types: Set<ActivityType>,
    ): HealthRead<List<HealthSession>> = read {
        buildList {
            var pageToken: String? = null
            do {
                val response = requireClient().readRecords(
                    ReadRecordsRequest(
                        recordType = ExerciseSessionRecord::class,
                        timeRangeFilter = between(fromMillis, toMillis),
                        pageSize = PAGE_SIZE,
                        pageToken = pageToken,
                    ),
                )
                response.records.mapNotNullTo(this) { record -> record.toHealthSession()?.takeIf { it.type in types } }
                pageToken = response.pageToken
            } while (pageToken != null)
        }
    }

    override suspend fun stepsDuring(session: HealthSession): HealthRead<Long?> = read {
        requireClient().aggregate(
            AggregateRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = between(session.startMillis, session.endMillis),
                dataOriginFilter = setOf(DataOrigin(session.sourcePackage)),
            ),
        )[StepsRecord.COUNT_TOTAL]
    }

    override suspend fun oldestRecordMillis(type: HealthDataType): HealthRead<Long?> = read {
        requireClient().readRecords(
            ReadRecordsRequest(
                recordType = type.recordClass(),
                timeRangeFilter = TimeRangeFilter.before(Instant.now()),
                ascendingOrder = true,
                pageSize = 1,
            ),
        ).records.firstOrNull()?.startMillis()
    }

    override suspend fun changesToken(types: Set<HealthDataType>): HealthRead<String> = read {
        requireClient().getChangesToken(ChangesTokenRequest(recordTypes = types.map { it.recordClass() }.toSet()))
    }

    override suspend fun changes(token: String): HealthRead<HealthChanges> = read {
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

    /** Runs a Health Connect call on IO and maps its failures. Cancellation is never swallowed. */
    // Any client failure must become a result, never a crash; the mapped result is what callers need.
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private suspend fun <T> read(block: suspend () -> T): HealthRead<T> = withContext(ioDispatcher) {
        try {
            HealthRead.Ok(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: HealthConnectUnavailable) {
            HealthRead.Unavailable
        } catch (e: SecurityException) {
            HealthRead.NoPermission
        } catch (e: Exception) {
            if (e.isRateLimit()) HealthRead.RateLimited else HealthRead.Failed(e)
        }
    }

    private class HealthConnectUnavailable : IllegalStateException("Health Connect is not available")

    private companion object {
        const val PAGE_SIZE = 1000
        const val MAX_CHANGE_PAGES = 20
        const val ANDROID_14 = 34

        fun between(fromMillis: Long, toMillis: Long): TimeRangeFilter =
            TimeRangeFilter.between(Instant.ofEpochMilli(fromMillis), Instant.ofEpochMilli(toMillis))

        /** Health Connect reports an exceeded quota as an exception whose message names the rate limit. */
        fun Throwable.isRateLimit(): Boolean = generateSequence(this) { it.cause }.any {
            it.message?.contains("rate limit", ignoreCase = true) == true ||
                it.message?.contains("quota", ignoreCase = true) == true
        }

        fun ExerciseSessionRecord.toHealthSession(): HealthSession? {
            val type = activityTypeOf(exerciseType) ?: return null
            val start = startTime.toEpochMilli()
            val end = endTime.toEpochMilli()
            val paused = segments
                .filter { it.segmentType == ExerciseSegment.EXERCISE_SEGMENT_TYPE_PAUSE }
                .sumOf { Duration.between(it.startTime, it.endTime).toMillis() }
            return HealthSession(
                id = metadata.id,
                startMillis = start,
                endMillis = end,
                zoneOffsetSeconds = startZoneOffset?.totalSeconds,
                hcType = exerciseType,
                type = type,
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
            )
        }
    }
}

/** Health Connect exercise types the app tracks (FIT scope 2026-11-30); everything else is ignored. */
internal fun activityTypeOf(hcType: Int): ActivityType? = when (hcType) {
    ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> ActivityType.WALKING
    ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> ActivityType.HIKING
    ExerciseSessionRecord.EXERCISE_TYPE_BIKING -> ActivityType.BIKING
    ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> ActivityType.BIKING_STATIONARY
    else -> null
}
