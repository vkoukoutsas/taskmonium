package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.ingest.UsageIngestor
import com.vkoukoutsas.taskmonium.core.data.mapping.toAppUsage
import com.vkoukoutsas.taskmonium.core.data.mapping.toDayTotal
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.DailyUsage
import com.vkoukoutsas.taskmonium.core.model.DayTotal
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.usagestats.UsageAccessChecker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject

/** Usage history. All reads come from Room (fast, works offline, survives the OS purging its log). */
interface UsageRepository {
    /** Apps used on [date], most used first. Excluded apps (launchers, System UI, user-hidden) are left out. */
    fun observeDailyUsage(date: LocalDate): Flow<DailyUsage>

    /** Total per day in [from, to], one entry per day (zero-filled). */
    fun observeDayTotals(from: LocalDate, to: LocalDate): Flow<List<DayTotal>>

    /** One app per day in [from, to], zero-filled. */
    fun observeAppDayTotals(packageName: String, from: LocalDate, to: LocalDate): Flow<List<DayTotal>>

    fun observeSessions(packageName: String, date: LocalDate): Flow<List<UsageSession>>

    /** First day with any data (null = nothing yet); used to stop "previous day" navigation. */
    fun observeFirstDay(): Flow<LocalDate?>

    /** When usage was last copied from the OS (wall clock millis). */
    val lastRefreshedAt: Flow<Long?>

    /** Pull new events from the OS now. */
    suspend fun refresh(): IngestResult

    /** Live check of the "Usage access" special permission (the user can revoke it any time in Settings). */
    fun hasUsageAccess(): Boolean
}

internal class OfflineFirstUsageRepository @Inject constructor(
    private val sessionDao: UsageSessionDao,
    private val ingestor: UsageIngestor,
    private val checkpoint: IngestionCheckpointDataSource,
    private val usageAccessChecker: UsageAccessChecker,
) : UsageRepository {

    override fun observeDailyUsage(date: LocalDate): Flow<DailyUsage> =
        sessionDao.observeAppUsageForDay(date.toEpochDay()).map { rows ->
            DailyUsage(date = date, apps = rows.filterNot { it.isExcluded }.map { it.toAppUsage() })
        }

    override fun observeDayTotals(from: LocalDate, to: LocalDate): Flow<List<DayTotal>> =
        sessionDao.observeDayTotals(from.toEpochDay(), to.toEpochDay()).map { rows ->
            zeroFill(from, to, rows.associate { it.dayEpoch to it.toDayTotal() })
        }

    override fun observeAppDayTotals(packageName: String, from: LocalDate, to: LocalDate): Flow<List<DayTotal>> =
        sessionDao.observeAppDayTotals(packageName, from.toEpochDay(), to.toEpochDay()).map { rows ->
            zeroFill(from, to, rows.associate { it.dayEpoch to it.toDayTotal() })
        }

    override fun observeSessions(packageName: String, date: LocalDate): Flow<List<UsageSession>> =
        sessionDao.observeSessions(packageName, date.toEpochDay()).map { list ->
            list.map { UsageSession(it.packageName, it.startMillis, it.endMillis, LocalDate.ofEpochDay(it.dayEpoch)) }
        }

    override fun observeFirstDay(): Flow<LocalDate?> = sessionDao.observeFirstDay().map {
        it?.let(LocalDate::ofEpochDay)
    }

    override val lastRefreshedAt: Flow<Long?> = checkpoint.lastIngestedAt

    override suspend fun refresh(): IngestResult = ingestor.ingest()

    override fun hasUsageAccess(): Boolean = usageAccessChecker.hasUsageAccess()

    private fun zeroFill(from: LocalDate, to: LocalDate, byDay: Map<Long, DayTotal>): List<DayTotal> =
        (from.toEpochDay()..to.toEpochDay()).map { day ->
            byDay[day] ?: DayTotal(LocalDate.ofEpochDay(day), foregroundMillis = 0, sessionCount = 0)
        }
}
