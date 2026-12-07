package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthConnectSync
import com.vkoukoutsas.taskmonium.core.database.dao.ActivitySessionRow
import com.vkoukoutsas.taskmonium.core.database.dao.FitnessDao
import com.vkoukoutsas.taskmonium.core.database.dao.HealthRecordDao
import com.vkoukoutsas.taskmonium.core.database.dao.KeyCount
import com.vkoukoutsas.taskmonium.core.database.dao.SensitiveRecordDao
import com.vkoukoutsas.taskmonium.core.database.entity.HiddenActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncDataSource
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncState
import com.vkoukoutsas.taskmonium.core.datastore.UserPreferencesDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthConnectStatus
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthPermissionNames
import com.vkoukoutsas.taskmonium.core.model.ActivitySession
import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessImportState
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.model.HealthStoredCounts
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** Starts the history import in the background (FIT-06); implemented by core:work. */
interface FitnessImportScheduler {
    /** Enqueue the import if it isn't queued or running; a running one is kept. */
    fun scheduleImport()
}

/** Fitness from Health Connect (FIT epic). All reads come from Room; [sync] copies new data first. */
@Suppress("TooManyFunctions") // reads, connection, sync and import, deletion, and HCD-12's permission questions
interface FitnessRepository {
    /** Stored hours of [metric] that start inside [range], oldest first. */
    fun observeHours(metric: FitnessMetric, range: TimeRange): Flow<List<FitnessHour>>

    /** Walks, hikes and rides overlapping [range], oldest first. */
    fun observeSessions(range: TimeRange): Flow<List<ActivitySession>>

    fun observeSession(id: String): Flow<ActivitySession?>

    /** FIT-19: sessions the user hid, newest first. */
    fun observeHiddenSessions(): Flow<List<ActivitySession>>

    fun observeIsHidden(id: String): Flow<Boolean>

    /** FIT-19: hide [id] from lists, totals and goals, or show it again. The imported row is kept either way. */
    suspend fun setHidden(id: String, hidden: Boolean)

    /** First instant with any stored fitness data (null = nothing yet). */
    fun observeFirstDataMillis(): Flow<Long?>

    /** Connection, last sync and import progress, for the Fitness tab, Goals and Settings. */
    val status: Flow<FitnessSyncStatus>

    /** Re-read availability and permissions (after the permission dialog or on resume). */
    suspend fun refreshConnection()

    /** FIT-07: catch up from the last day with data to now. Never throws except for cancellation. */
    suspend fun sync(): FitnessSyncResult

    /** Start the history import if something isn't imported yet (new connection, new permission, new item). */
    suspend fun importIfNeeded()

    /** Settings → Re-import history: read everything again; nothing is deleted. */
    suspend fun reimportHistory()

    /** Settings → Disconnect: revoke Health Connect access, keep the imported data. */
    suspend fun disconnect()

    /**
     * PROD-12 B, Settings → Delete fitness data: disconnects first when connected (so nothing is read back right
     * away), then deletes every imported step hour and activity. Connecting again imports the history again.
     */
    suspend fun deleteFitnessData()

    /**
     * HCD-12: every data permission this build offers (H6: release = shipped features only), routes, and the optional
     * history and background ones the phone offers.
     */
    suspend fun permissionsToRequest(): Set<String>

    /** HCD-12: the types this build may ask for (its manifest), for the rationale screen; no Health Connect needed. */
    fun declaredTypes(): Set<HealthDataType>

    /** HCD-10: this build may ask for every exercise route. */
    fun routesDeclared(): Boolean

    /** HCD-12: stored rows per type (rows deleted in Health Connect are not counted); types with none are left out. */
    fun observeStoredCounts(): Flow<Map<HealthDataType, Int>>
}

@Singleton
@Suppress("LongParameterList", "TooManyFunctions") // implements FitnessRepository over the tables and Health Connect
internal class DefaultFitnessRepository @Inject constructor(
    private val dao: FitnessDao,
    private val records: HealthRecordDao,
    private val sensitive: SensitiveRecordDao,
    private val sync: HealthConnectSync,
    private val healthStatus: HealthConnectStatus,
    private val syncState: HealthSyncDataSource,
    private val userPreferences: UserPreferencesDataSource,
    private val scheduler: FitnessImportScheduler,
    private val timeSource: TimeSource,
) : FitnessRepository {

    private val connection = MutableStateFlow(Connection(HealthAvailability.AVAILABLE, HealthPermissionState.NONE))

    override fun observeHours(metric: FitnessMetric, range: TimeRange): Flow<List<FitnessHour>> =
        dao.observeHours(metric.key, range.fromMillis, range.toMillis).map { rows ->
            rows.map { FitnessHour(metric, it.startMs, it.value) }
        }

    override fun observeSessions(range: TimeRange): Flow<List<ActivitySession>> =
        dao.observeSessionsInRange(range.fromMillis, range.toMillis).map { rows -> rows.mapNotNull { it.toModel() } }

    override fun observeSession(id: String): Flow<ActivitySession?> = dao.observeSession(id).map { it?.toModel() }

    override fun observeHiddenSessions(): Flow<List<ActivitySession>> =
        dao.observeHiddenSessions().map { rows -> rows.mapNotNull { it.toModel() } }

    override fun observeIsHidden(id: String): Flow<Boolean> = dao.observeIsHidden(id)

    override suspend fun setHidden(id: String, hidden: Boolean) {
        if (hidden) dao.hide(HiddenActivitySessionEntity(id, timeSource.nowMillis())) else dao.unhide(id)
    }

    override fun observeFirstDataMillis(): Flow<Long?> =
        combine(dao.observeEarliestHourStart(), dao.observeEarliestSessionStart()) { hour, session ->
            listOfNotNull(hour, session).minOrNull()
        }

    override val status: Flow<FitnessSyncStatus> = combine(
        connection,
        syncState.state,
        userPreferences.userPreferences.map { it.fitnessEnabled },
    ) { conn, state, enabled ->
        FitnessSyncStatus(
            availability = conn.availability,
            permissions = conn.permissions,
            enabled = enabled,
            lastSyncAt = state.lastSyncAt,
            lastSyncFailed = state.lastSyncFailed,
            import = state.toImportState(),
            disconnectedAt = state.disconnectedAt,
            importedTypes = HealthDataType.importedTypes(state.importedItems),
        )
    }

    override suspend fun refreshConnection() {
        val availability = healthStatus.availability()
        val permissions = if (availability == HealthAvailability.AVAILABLE) {
            healthStatus.permissions()
        } else {
            HealthPermissionState.NONE
        }
        // Granting access again after Disconnect reconnects; the catch-up then covers the gap.
        if (permissions.anyData && syncState.current().disconnectedAt != null) syncState.setDisconnected(null)
        connection.value = Connection(availability, permissions)
    }

    @Suppress("TooGenericExceptionCaught") // any failure must become a result, never a crash
    override suspend fun sync(): FitnessSyncResult = try {
        sync.catchUp()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        FitnessSyncResult.Failed(e)
    }

    override suspend fun importIfNeeded() {
        if (sync.itemsToImport().isNotEmpty()) scheduler.scheduleImport()
    }

    override suspend fun reimportHistory() {
        syncState.resetImport()
        importIfNeeded()
    }

    override suspend fun disconnect() {
        healthStatus.revokeAll()
        syncState.setDisconnected(System.currentTimeMillis())
        refreshConnection()
    }

    override suspend fun deleteFitnessData() {
        refreshConnection()
        if (connection.value.permissions.anyData) disconnect()
        sync.deleteAll()
    }

    override suspend fun permissionsToRequest(): Set<String> =
        HealthPermissionNames.toRequest(healthStatus.permissions())

    override fun declaredTypes(): Set<HealthDataType> = healthStatus.declaredTypes()

    override fun routesDeclared(): Boolean = healthStatus.routesDeclared()

    override fun observeStoredCounts(): Flow<Map<HealthDataType, Int>> = combine(
        dao.observeHourCounts(),
        dao.observeSessionCount(),
        records.observeSleepCount(),
        records.observeRecordCounts(),
        sensitive.observeRecordCounts(),
    ) { hours, sessions, nights, main, cycle ->
        HealthStoredCounts.of(hours.byKey(), sessions, nights, main.byKey(), cycle.byKey())
    }

    private data class Connection(val availability: HealthAvailability, val permissions: HealthPermissionState)

    private companion object {
        /** Health Connect's RecordingMethod.MANUAL_ENTRY. */
        const val RECORDING_MANUAL = 3

        fun List<KeyCount>.byKey(): Map<String, Int> = associate { it.key to it.count }

        fun HealthSyncState.toImportState() = FitnessImportState(
            running = importingItems.isNotEmpty() && !importDone,
            done = importDone,
            importedBackTo = importCursorDay?.let(LocalDate::ofEpochDay),
            floor = importFloorDay?.let(LocalDate::ofEpochDay),
            pausedByRateLimit = importRateLimited,
        )

        fun ActivitySessionRow.toModel(): ActivitySession? {
            val type = ActivityType.fromKey(session.activity) ?: return null
            return ActivitySession(
                id = session.hcId,
                startMillis = session.startMs,
                endMillis = session.endMs,
                type = type,
                title = session.title,
                sourcePackage = session.sourcePackage,
                activeMillis = session.activeMs,
                isManual = session.recordingMethod == RECORDING_MANUAL,
                zoneOffsetSeconds = session.zoneOffsetSeconds,
                steps = steps?.toLong(),
            )
        }
    }
}
