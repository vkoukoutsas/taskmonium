package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.model.ActivitySession
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessImportState
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** In-memory [FitnessRepository]: set hours, sessions and status; counts syncs. Connected with every permission. */
@Suppress("TooManyFunctions") // implements the whole FitnessRepository API plus setters
class TestFitnessRepository : FitnessRepository {
    private val hours = MutableStateFlow<List<FitnessHour>>(emptyList())
    private val sessions = MutableStateFlow<List<ActivitySession>>(emptyList())
    private val statusFlow = MutableStateFlow(CONNECTED)

    var syncResult: FitnessSyncResult = FitnessSyncResult.Success(0, 0)
    var syncCount = 0
        private set
    var importRequests = 0
        private set
    var reimportRequests = 0
        private set
    var disconnects = 0
        private set
    var deletes = 0
        private set

    fun setHours(list: List<FitnessHour>) {
        hours.value = list
    }

    fun setSessions(list: List<ActivitySession>) {
        sessions.value = list
    }

    fun setStatus(status: FitnessSyncStatus) {
        statusFlow.value = status
    }

    fun updateStatus(block: (FitnessSyncStatus) -> FitnessSyncStatus) = statusFlow.update(block)

    override fun observeHours(metric: FitnessMetric, range: TimeRange): Flow<List<FitnessHour>> = hours.map { list ->
        list.filter { it.metric == metric && it.startMillis >= range.fromMillis && it.startMillis < range.toMillis }
            .sortedBy { it.startMillis }
    }

    override fun observeSessions(range: TimeRange): Flow<List<ActivitySession>> =
        combine(sessions, hiddenIds) { list, hidden ->
            list.filter { it.id !in hidden && it.endMillis > range.fromMillis && it.startMillis < range.toMillis }
                .sortedBy { it.startMillis }
        }

    override fun observeSession(id: String): Flow<ActivitySession?> = sessions.map { list -> list.find { it.id == id } }

    /** FIT-19: ids the user hid. */
    val hiddenIds = MutableStateFlow<Set<String>>(emptySet())

    override fun observeHiddenSessions(): Flow<List<ActivitySession>> = combine(sessions, hiddenIds) { list, hidden ->
        list.filter { it.id in hidden }.sortedByDescending { it.startMillis }
    }

    override fun observeIsHidden(id: String): Flow<Boolean> = hiddenIds.map { id in it }

    override suspend fun setHidden(id: String, hidden: Boolean) {
        hiddenIds.value = if (hidden) hiddenIds.value + id else hiddenIds.value - id
    }

    override fun observeFirstDataMillis(): Flow<Long?> = hours.map { h ->
        listOfNotNull(h.minOfOrNull { it.startMillis }, sessions.value.minOfOrNull { it.startMillis }).minOrNull()
    }

    override val status: Flow<FitnessSyncStatus> = statusFlow

    override suspend fun refreshConnection() = Unit

    override suspend fun sync(): FitnessSyncResult {
        syncCount++
        return syncResult
    }

    override suspend fun importIfNeeded() {
        importRequests++
    }

    override suspend fun reimportHistory() {
        reimportRequests++
    }

    override suspend fun disconnect() {
        disconnects++
        statusFlow.update { it.copy(permissions = HealthPermissionState.NONE, disconnectedAt = 1) }
    }

    override suspend fun deleteFitnessData() {
        deletes++
        if (statusFlow.value.connected) disconnect()
        hours.value = emptyList()
        sessions.value = emptyList()
        statusFlow.update {
            it.copy(import = FitnessImportState(running = false, done = false, importedBackTo = null, floor = null))
        }
    }

    override suspend fun permissionsToRequest(): Set<String> = setOf("android.permission.health.READ_STEPS")

    /** HCD-12: what [declaredTypes] returns. */
    var declared: Set<HealthDataType> = HealthPermissionState.DEFAULT_OFFERED

    override fun declaredTypes(): Set<HealthDataType> = declared

    var routes: Boolean = false

    override fun routesDeclared(): Boolean = routes

    /** HCD-12: what [observeStoredCounts] emits. */
    val storedCounts = MutableStateFlow<Map<HealthDataType, Int>>(emptyMap())

    override fun observeStoredCounts(): Flow<Map<HealthDataType, Int>> = storedCounts

    companion object {
        val CONNECTED = FitnessSyncStatus(
            availability = HealthAvailability.AVAILABLE,
            permissions = HealthPermissionState(steps = true, exercise = true, history = true, background = true),
            enabled = true,
            lastSyncAt = null,
            lastSyncFailed = false,
            import = FitnessImportState(running = false, done = true, importedBackTo = null, floor = null),
            disconnectedAt = null,
        )
    }
}
