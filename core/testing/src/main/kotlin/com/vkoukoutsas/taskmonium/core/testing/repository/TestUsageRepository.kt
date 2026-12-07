package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.DeviceInfo
import com.vkoukoutsas.taskmonium.core.model.RangeTotal
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/**
 * In-memory fake. Tests push data with [setSessions] and [setApps] and assert on emitted UI state. Range queries
 * (RANGE-02) are computed from them, clipped like the real DAO.
 */
@Suppress("TooManyFunctions") // fakes the whole UsageRepository API
class TestUsageRepository : UsageRepository {
    private val sessions = MutableStateFlow<List<UsageSession>>(emptyList())
    private val apps = MutableStateFlow<Map<String, TrackedApp>>(emptyMap())
    private val firstDay = MutableStateFlow<LocalDate?>(null)
    private val lastRefreshed = MutableStateFlow<Long?>(null)

    var usageAccess = true
    var refreshResult: IngestResult = IngestResult.Success(0)
    var refreshCount = 0
        private set

    /** When set, refresh() suspends until it completes: lets tests observe a refresh in flight or cancel it. */
    var refreshGate: CompletableDeferred<Unit>? = null

    /** Wall-clock time a successful refresh records (like the real checkpoint); null = leave it unchanged. */
    var successfulRefreshAt: Long? = null

    fun setLastRefreshedAt(millis: Long?) {
        lastRefreshed.value = millis
    }

    fun setSessions(list: List<UsageSession>) {
        sessions.value = list
    }

    /** App metadata for range queries (label, hidden flag). Unknown packages fall back to the package name. */
    fun setApps(list: List<TrackedApp>) {
        apps.value = list.associateBy { it.packageName }
    }

    fun setFirstDay(day: LocalDate?) {
        firstDay.value = day
    }

    /** DATA-10: sessions of imported phones, by device id. */
    val deviceSessions = MutableStateFlow<Map<String, List<UsageSession>>>(emptyMap())

    /** DATA-10: imported phones the filter offers. */
    val otherDevices = MutableStateFlow<List<DeviceInfo>>(emptyList())

    override fun observeOtherDevices(): Flow<List<DeviceInfo>> = otherDevices

    private fun source(devices: DeviceFilter): Flow<List<UsageSession>> =
        combine(sessions, deviceSessions) { own, others ->
            when (devices) {
                DeviceFilter.ThisPhone -> own
                DeviceFilter.AllDevices -> own + others.values.flatten()
                is DeviceFilter.Device -> others[devices.id].orEmpty()
            }
        }

    override fun observeAppUsageInRange(
        range: TimeRange,
        includeExcluded: Boolean,
        devices: DeviceFilter,
    ): Flow<List<AppUsage>> = combine(source(devices), apps) { list, meta ->
        list.filter { range.overlapMillis(it.startMillis, it.endMillis) > 0 }
            .groupBy { it.packageName }
            .map { (pkg, s) ->
                AppUsage(
                    app = meta[pkg] ?: TrackedApp(pkg, pkg),
                    foregroundMillis = s.sumOf { range.overlapMillis(it.startMillis, it.endMillis) },
                    sessionCount = s.opensIn(range, list),
                    lastUsedAtMillis = s.maxOf { minOf(it.endMillis, range.toMillis) },
                )
            }
            .filter { includeExcluded || !it.app.isExcluded }
            .sortedByDescending { it.foregroundMillis }
    }

    override fun observeTotalInRange(range: TimeRange, packageName: String?, devices: DeviceFilter): Flow<RangeTotal> =
        combine(observeSessionsInRange(range, packageName, devices), source(devices)) { inRange, all ->
            val clipped = inRange.map { range.overlapMillis(it.startMillis, it.endMillis) }
            RangeTotal(clipped.sum(), inRange.opensIn(range, all), clipped.maxOrNull() ?: 0)
        }

    // overlapMillis > 0 also makes an empty range (from = to) match nothing, like the DAO.
    override fun observeSessionsInRange(
        range: TimeRange,
        packageName: String?,
        devices: DeviceFilter,
    ): Flow<List<UsageSession>> = combine(source(devices), apps) { list, meta ->
        list.filter { range.overlapMillis(it.startMillis, it.endMillis) > 0 }
            .filter { it.matches(packageName, meta) }
            .sortedBy { it.startMillis }
    }

    /** Same rule as the DAO (RANGE-12): starts inside [range] that don't continue a same-app piece in [all]. */
    private fun List<UsageSession>.opensIn(range: TimeRange, all: List<UsageSession>): Int {
        val ends = all.mapTo(HashSet()) { it.packageName to it.endMillis }
        return count {
            it.startMillis >= range.fromMillis && it.startMillis < range.toMillis &&
                (it.packageName to it.startMillis) !in ends
        }
    }

    override fun observeFirstDay(devices: DeviceFilter): Flow<LocalDate?> = firstDay

    /** TRK-06: unlock instants. */
    val unlocks = MutableStateFlow<List<Long>>(emptyList())

    override fun observeUnlocks(range: TimeRange): Flow<Int> =
        unlocks.map { list -> list.count { it >= range.fromMillis && it < range.toMillis } }

    override val lastRefreshedAt: Flow<Long?> = lastRefreshed

    override suspend fun refresh(): IngestResult {
        refreshCount++
        refreshGate?.await()
        val result = refreshResult
        if (result is IngestResult.Success) successfulRefreshAt?.let { lastRefreshed.value = it }
        return result
    }

    override fun hasUsageAccess(): Boolean = usageAccess

    /** Same rule as the DAO: no package = all non-hidden apps; a package = that app only, even when hidden. */
    private fun UsageSession.matches(packageName: String?, meta: Map<String, TrackedApp>): Boolean =
        if (packageName == null) meta[this.packageName]?.isExcluded != true else this.packageName == packageName
}
