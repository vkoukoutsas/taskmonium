package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.DailyUsage
import com.vkoukoutsas.taskmonium.core.model.DayTotal
import com.vkoukoutsas.taskmonium.core.model.MonthTotal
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
import java.time.YearMonth

/**
 * In-memory fake. Tests push data with [setDailyUsage] etc. and assert on emitted UI state.
 * Day queries read [setDailyUsage]; range queries (RANGE-02) are computed from [setSessions] + [setApps], clipped
 * like the real DAO.
 */
@Suppress("TooManyFunctions") // fakes the whole UsageRepository API
class TestUsageRepository : UsageRepository {
    private val daily = MutableStateFlow<Map<LocalDate, DailyUsage>>(emptyMap())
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

    fun setDailyUsage(usage: DailyUsage) {
        daily.value = daily.value + (usage.date to usage)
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

    override fun observeDailyUsage(date: LocalDate): Flow<DailyUsage> =
        daily.map { it[date] ?: DailyUsage(date, emptyList()) }

    // Day totals = what setDailyUsage gave for that day + the sessions recorded on it (tests normally use one of them).
    override fun observeDayTotals(from: LocalDate, to: LocalDate): Flow<List<DayTotal>> =
        combine(daily, sessions, apps) { map, list, meta ->
            (from.toEpochDay()..to.toEpochDay()).map(LocalDate::ofEpochDay).map { d ->
                val u = map[d]
                val s = list.filter { it.day == d && it.matches(null, meta) }
                DayTotal(
                    d,
                    (u?.totalForegroundMillis ?: 0) + s.sumOf { it.durationMillis },
                    (u?.totalSessions ?: 0) + s.size,
                )
            }
        }

    override fun observeAppDayTotals(packageName: String, from: LocalDate, to: LocalDate): Flow<List<DayTotal>> =
        combine(daily, sessions) { map, list ->
            (from.toEpochDay()..to.toEpochDay()).map(LocalDate::ofEpochDay).map { d ->
                val app = map[d]?.apps?.firstOrNull { it.app.packageName == packageName }
                val s = list.filter { it.day == d && it.packageName == packageName }
                DayTotal(
                    d,
                    (app?.foregroundMillis ?: 0) + s.sumOf { it.durationMillis },
                    (app?.sessionCount ?: 0) + s.size,
                )
            }
        }

    override fun observeSessions(packageName: String, date: LocalDate): Flow<List<UsageSession>> =
        sessions.map { list -> list.filter { it.packageName == packageName && it.day == date } }

    override fun observeAppUsageInRange(range: TimeRange, includeExcluded: Boolean): Flow<List<AppUsage>> =
        combine(sessions, apps) { list, meta ->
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

    override fun observeTotalInRange(range: TimeRange, packageName: String?): Flow<RangeTotal> =
        combine(observeSessionsInRange(range, packageName), sessions) { inRange, all ->
            val clipped = inRange.map { range.overlapMillis(it.startMillis, it.endMillis) }
            RangeTotal(clipped.sum(), inRange.opensIn(range, all), clipped.maxOrNull() ?: 0)
        }

    // overlapMillis > 0 also makes an empty range (from = to) match nothing, like the DAO.
    override fun observeSessionsInRange(range: TimeRange, packageName: String?): Flow<List<UsageSession>> =
        combine(sessions, apps) { list, meta ->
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

    override fun observeMonthTotals(from: YearMonth, to: YearMonth, packageName: String?): Flow<List<MonthTotal>> =
        combine(sessions, apps) { list, meta ->
            val relevant = list.filter { it.matches(packageName, meta) }
            generateSequence(from) { it.plusMonths(1) }.takeWhile { !it.isAfter(to) }.map { month ->
                val inMonth = relevant.filter { YearMonth.from(it.day) == month }
                MonthTotal(month, inMonth.sumOf { it.durationMillis }, inMonth.size)
            }.toList()
        }

    override fun observeFirstDay(): Flow<LocalDate?> = firstDay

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
