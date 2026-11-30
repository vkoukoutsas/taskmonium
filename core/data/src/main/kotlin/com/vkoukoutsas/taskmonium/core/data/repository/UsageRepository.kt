package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.ingest.UsageIngestor
import com.vkoukoutsas.taskmonium.core.data.mapping.toAppUsage
import com.vkoukoutsas.taskmonium.core.data.mapping.toDayTotal
import com.vkoukoutsas.taskmonium.core.data.mapping.toMonthTotal
import com.vkoukoutsas.taskmonium.core.data.mapping.toRangeTotal
import com.vkoukoutsas.taskmonium.core.data.mapping.toUsageSession
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.DailyUsage
import com.vkoukoutsas.taskmonium.core.model.DayTotal
import com.vkoukoutsas.taskmonium.core.model.MonthTotal
import com.vkoukoutsas.taskmonium.core.model.RangeTotal
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.usagestats.UsageAccessChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.YearMonth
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

    // --- Ranges (RANGE-02): any [from, to); sessions crossing an edge count only their part inside. ---

    /** Apps used in [range] with clipped totals, most used first. Hidden apps are left out unless [includeExcluded]. */
    fun observeAppUsageInRange(range: TimeRange, includeExcluded: Boolean = false): Flow<List<AppUsage>>

    /** Clipped total of [range]: all non-excluded apps, or only [packageName] (even when hidden). */
    fun observeTotalInRange(range: TimeRange, packageName: String? = null): Flow<RangeTotal>

    /** Sessions overlapping [range], NOT clipped (callers clip with [TimeRange.overlapMillis]), oldest first. */
    fun observeSessionsInRange(range: TimeRange, packageName: String? = null): Flow<List<UsageSession>>

    /** Totals per month in [from, to], zero-filled: all non-excluded apps, or only [packageName]. */
    fun observeMonthTotals(from: YearMonth, to: YearMonth, packageName: String? = null): Flow<List<MonthTotal>>

    /** First day with any data (null = nothing yet); used to stop "previous day" navigation. */
    fun observeFirstDay(): Flow<LocalDate?>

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

@Suppress("TooManyFunctions") // implements the whole UsageRepository API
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
        sessionDao.observeSessions(packageName, date.toEpochDay()).map { list -> list.map { it.toUsageSession() } }

    override fun observeAppUsageInRange(range: TimeRange, includeExcluded: Boolean): Flow<List<AppUsage>> =
        sessionDao.observeAppUsageInRange(range.fromMillis, range.toMillis, range.scanFromDay(), range.scanToDay())
            .map { rows -> rows.filter { includeExcluded || !it.isExcluded }.map { it.toAppUsage() } }

    override fun observeTotalInRange(range: TimeRange, packageName: String?): Flow<RangeTotal> =
        sessionDao.observeTotalInRange(
            range.fromMillis,
            range.toMillis,
            range.scanFromDay(),
            range.scanToDay(),
            packageName,
        ).map { it.toRangeTotal() }

    override fun observeSessionsInRange(range: TimeRange, packageName: String?): Flow<List<UsageSession>> =
        sessionDao.observeSessionsInRange(
            range.fromMillis,
            range.toMillis,
            range.scanFromDay(),
            range.scanToDay(),
            packageName,
        ).map { list -> list.map { it.toUsageSession() } }

    override fun observeMonthTotals(from: YearMonth, to: YearMonth, packageName: String?): Flow<List<MonthTotal>> =
        sessionDao.observeMonthTotals(from.atDay(1).toEpochDay(), to.atEndOfMonth().toEpochDay(), packageName)
            .map { rows ->
                val byMonth = rows.associate { YearMonth.of(it.year, it.month) to it.toMonthTotal() }
                generateSequence(from) { it.plusMonths(1) }
                    .takeWhile { !it.isAfter(to) }
                    .map { month -> byMonth[month] ?: MonthTotal(month, foregroundMillis = 0, sessionCount = 0) }
                    .toList()
            }

    override fun observeFirstDay(): Flow<LocalDate?> = sessionDao.observeFirstDay().map {
        it?.let(LocalDate::ofEpochDay)
    }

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

    // One day of margin on both sides: a session's day_epoch was recorded in the zone current at the time, which may
    // differ from the zone the range was resolved in. The ms condition does the exact filtering.
    private fun TimeRange.scanFromDay(): Long = firstDay.toEpochDay() - 1
    private fun TimeRange.scanToDay(): Long = lastDay.toEpochDay() + 1

    private fun zeroFill(from: LocalDate, to: LocalDate, byDay: Map<Long, DayTotal>): List<DayTotal> =
        (from.toEpochDay()..to.toEpochDay()).map { day ->
            byDay[day] ?: DayTotal(LocalDate.ofEpochDay(day), foregroundMillis = 0, sessionCount = 0)
        }
}
