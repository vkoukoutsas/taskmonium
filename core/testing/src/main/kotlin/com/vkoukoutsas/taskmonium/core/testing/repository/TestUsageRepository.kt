package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.DailyUsage
import com.vkoukoutsas.taskmonium.core.model.DayTotal
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** In-memory fake. Tests push data with [setDailyUsage] etc. and assert on emitted UI state. */
class TestUsageRepository : UsageRepository {
    private val daily = MutableStateFlow<Map<LocalDate, DailyUsage>>(emptyMap())
    private val sessions = MutableStateFlow<List<UsageSession>>(emptyList())
    private val firstDay = MutableStateFlow<LocalDate?>(null)
    private val lastRefreshed = MutableStateFlow<Long?>(null)

    var usageAccess = true
    var refreshResult: IngestResult = IngestResult.Success(0)
    var refreshCount = 0
        private set

    fun setDailyUsage(usage: DailyUsage) {
        daily.value = daily.value + (usage.date to usage)
    }

    fun setSessions(list: List<UsageSession>) {
        sessions.value = list
    }

    fun setFirstDay(day: LocalDate?) {
        firstDay.value = day
    }

    override fun observeDailyUsage(date: LocalDate): Flow<DailyUsage> =
        daily.map { it[date] ?: DailyUsage(date, emptyList()) }

    override fun observeDayTotals(from: LocalDate, to: LocalDate): Flow<List<DayTotal>> = daily.map { map ->
        (from.toEpochDay()..to.toEpochDay()).map(LocalDate::ofEpochDay).map { d ->
            val u = map[d]
            DayTotal(d, u?.totalForegroundMillis ?: 0, u?.totalSessions ?: 0)
        }
    }

    override fun observeAppDayTotals(packageName: String, from: LocalDate, to: LocalDate): Flow<List<DayTotal>> =
        daily.map { map ->
            (from.toEpochDay()..to.toEpochDay()).map(LocalDate::ofEpochDay).map { d ->
                val app = map[d]?.apps?.firstOrNull { it.app.packageName == packageName }
                DayTotal(d, app?.foregroundMillis ?: 0, app?.sessionCount ?: 0)
            }
        }

    override fun observeSessions(packageName: String, date: LocalDate): Flow<List<UsageSession>> =
        sessions.map { list -> list.filter { it.packageName == packageName && it.day == date } }

    override fun observeFirstDay(): Flow<LocalDate?> = firstDay

    override val lastRefreshedAt: Flow<Long?> = lastRefreshed

    override suspend fun refresh(): IngestResult {
        refreshCount++
        return refreshResult
    }

    override fun hasUsageAccess(): Boolean = usageAccess
}
