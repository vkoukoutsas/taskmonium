package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.ingest.UsageIngestor
import com.vkoukoutsas.taskmonium.core.data.mapping.toAppUsage
import com.vkoukoutsas.taskmonium.core.data.mapping.toRangeTotal
import com.vkoukoutsas.taskmonium.core.data.mapping.toUsageSession
import com.vkoukoutsas.taskmonium.core.database.dao.DeviceDao
import com.vkoukoutsas.taskmonium.core.database.dao.UnlockEventDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.DeviceInfo
import com.vkoukoutsas.taskmonium.core.model.RangeTotal
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.usagestats.UsageAccessChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject

/** Usage history. All reads come from Room (fast, works offline, survives the OS purging its log). */
interface UsageRepository {
    // Ranges (RANGE-02): any [from, to); sessions crossing an edge count only their part inside. The recorded-day
    // queries were removed (ARCH-04): every reader works in the viewing zone's instants. Nothing after the end of
    // today is returned (clock-ahead rule, RES-07).

    /** Apps used in [range] with clipped totals, most used first. Hidden apps are left out unless [includeExcluded]. */
    // DATA-10: [DeviceFilter] picks whose sessions count; goals and limits always use the default (this phone).
    fun observeAppUsageInRange(
        range: TimeRange,
        includeExcluded: Boolean = false,
        devices: DeviceFilter = DeviceFilter.ThisPhone,
    ): Flow<List<AppUsage>>

    /** Clipped total of [range]: all non-excluded apps, or only [packageName] (even when hidden). */
    fun observeTotalInRange(
        range: TimeRange,
        packageName: String? = null,
        devices: DeviceFilter = DeviceFilter.ThisPhone,
    ): Flow<RangeTotal>

    /** Sessions overlapping [range], NOT clipped (callers clip with [TimeRange.overlapMillis]), oldest first. */
    fun observeSessionsInRange(
        range: TimeRange,
        packageName: String? = null,
        devices: DeviceFilter = DeviceFilter.ThisPhone,
    ): Flow<List<UsageSession>>

    /** First day with any data (null = nothing yet); used to stop "previous day" navigation. */
    fun observeFirstDay(devices: DeviceFilter = DeviceFilter.ThisPhone): Flow<LocalDate?>

    /** DATA-10: imported phones other than this one (empty until another phone's export is imported). */
    fun observeOtherDevices(): Flow<List<DeviceInfo>> = flowOf(emptyList())

    /** TRK-06: unlocks (keyguard dismissed) in [range], by instant. */
    fun observeUnlocks(range: TimeRange): Flow<Int> = flowOf(0)

    /** When usage was last copied from the OS (wall clock millis). */
    val lastRefreshedAt: Flow<Long?>

    /**
     * Pull new events from the OS now. Never throws except for cancellation: failures come back as
     * [IngestResult.Failed] with stored data unchanged (TRK-13). Worker and UI runs are serialized.
     */
    suspend fun refresh(): IngestResult

    /** Live check of the "Usage access" special permission (the user can revoke it any time in Settings). */
    fun hasUsageAccess(): Boolean
}

internal class OfflineFirstUsageRepository @Inject constructor(
    private val sessionDao: UsageSessionDao,
    private val ingestor: UsageIngestor,
    private val checkpoint: IngestionCheckpointDataSource,
    private val usageAccessChecker: UsageAccessChecker,
    private val timeSource: TimeSource,
    private val unlockDao: UnlockEventDao,
    private val deviceDao: DeviceDao,
) : UsageRepository {
    override fun observeUnlocks(range: TimeRange): Flow<Int> =
        unlockDao.observeCount(range.fromMillis, range.visibleToMillis())

    override fun observeAppUsageInRange(
        range: TimeRange,
        includeExcluded: Boolean,
        devices: DeviceFilter,
    ): Flow<List<AppUsage>> = sessionDao.observeAppUsageInRange(
        range.fromMillis,
        range.visibleToMillis(),
        range.scanFromDay(),
        range.scanToDay(),
        includeExcluded,
        devices.isAll(),
        devices.deviceId(),
    ).map { rows -> rows.map { it.toAppUsage() } }

    override fun observeTotalInRange(range: TimeRange, packageName: String?, devices: DeviceFilter): Flow<RangeTotal> =
        sessionDao.observeTotalInRange(
            range.fromMillis,
            range.visibleToMillis(),
            range.scanFromDay(),
            range.scanToDay(),
            packageName,
            devices.isAll(),
            devices.deviceId(),
        ).map { it.toRangeTotal() }

    override fun observeSessionsInRange(
        range: TimeRange,
        packageName: String?,
        devices: DeviceFilter,
    ): Flow<List<UsageSession>> = sessionDao.observeSessionsInRange(
        range.fromMillis,
        range.visibleToMillis(),
        range.scanFromDay(),
        range.scanToDay(),
        packageName,
        devices.isAll(),
        devices.deviceId(),
    ).map { list -> list.map { it.toUsageSession() } }

    override fun observeFirstDay(devices: DeviceFilter): Flow<LocalDate?> =
        sessionDao.observeFirstDay(devices.isAll(), devices.deviceId()).map { it?.let(LocalDate::ofEpochDay) }

    override fun observeOtherDevices(): Flow<List<DeviceInfo>> =
        deviceDao.observeOtherPhones().map { rows -> rows.map { DeviceInfo(it.id, it.label) } }

    override val lastRefreshedAt: Flow<Long?> = checkpoint.lastIngestedAt

    @Suppress("TooGenericExceptionCaught") // any failure must become a recoverable result, never a crash
    override suspend fun refresh(): IngestResult = try {
        ingestor.ingest()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        IngestResult.Failed(e)
    }

    override fun hasUsageAccess(): Boolean = usageAccessChecker.hasUsageAccess()

    /**
     * Clock-ahead rule (RES-07, decided 2026-12-01): sessions recorded while the phone's clock ran ahead keep their
     * timestamps but stay hidden until their day arrives. Every read stops at the end of today; a query built after
     * midnight (the clock re-emits then) shows the next day.
     */
    private fun TimeRange.visibleToMillis(): Long {
        val zone = timeSource.zone()
        val endOfToday = timeSource.today().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return minOf(toMillis, endOfToday).coerceAtLeast(fromMillis)
    }

    // Two days of margin on both sides: a session's day_epoch was recorded in the zone current at the time, which may
    // differ from the viewing zone by up to 26 hours (UTC-12 to UTC+14). The ms condition does the exact filtering.
    private fun TimeRange.scanFromDay(): Long = firstDay.toEpochDay() - DAY_INDEX_MARGIN
    private fun TimeRange.scanToDay(): Long = lastDay.toEpochDay() + DAY_INDEX_MARGIN
}

private const val DAY_INDEX_MARGIN = 2L

private fun DeviceFilter.isAll(): Boolean = this == DeviceFilter.AllDevices

private fun DeviceFilter.deviceId(): String? = (this as? DeviceFilter.Device)?.id
