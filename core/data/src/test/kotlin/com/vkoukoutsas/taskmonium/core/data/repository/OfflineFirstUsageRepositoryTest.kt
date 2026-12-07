package com.vkoukoutsas.taskmonium.core.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestionPolicies
import com.vkoukoutsas.taskmonium.core.data.ingest.UsageIngestor
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.database.dao.DeviceDao
import com.vkoukoutsas.taskmonium.core.database.dao.UnlockEventDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.database.entity.TrackingPolicyEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UnlockEventEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.AppDayUsageRow
import com.vkoukoutsas.taskmonium.core.database.model.DayBoundsRow
import com.vkoukoutsas.taskmonium.core.database.model.RangeTotalRow
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.usagestats.InstalledAppInfo
import com.vkoukoutsas.taskmonium.core.usagestats.InstalledAppsDataSource
import com.vkoukoutsas.taskmonium.core.usagestats.RawUsageEvent
import com.vkoukoutsas.taskmonium.core.usagestats.UsageAccessChecker
import com.vkoukoutsas.taskmonium.core.usagestats.UsageEventsDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class OfflineFirstUsageRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 11, 30)
    private val dataStoreScope = CoroutineScope(SupervisorJob())

    private val sessionDao = RecordingSessionDao()
    private val unlockDao = RecordingUnlockDao()
    private val clock = MutableTimeSource(zone, at(today, 12, 0))
    private val os = FakeOs()
    private val checkpoint = IngestionCheckpointDataSource(
        PreferenceDataStoreFactory.create(scope = dataStoreScope) { tmp.newFile("ingestion.preferences_pb") },
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun repository(): OfflineFirstUsageRepository {
        val ingestor = UsageIngestor(
            eventsDataSource = os,
            usageAccessChecker = os,
            installedApps = os,
            sessionDao = sessionDao,
            appDao = NoopAppDao,
            checkpoint = checkpoint,
            policies = NoopPolicies,
            unlocks = unlockDao,
            timeSource = clock,
            defaultDispatcher = UnconfinedTestDispatcher(),
        )
        return OfflineFirstUsageRepository(
            sessionDao = sessionDao,
            ingestor = ingestor,
            checkpoint = checkpoint,
            usageAccessChecker = os,
            timeSource = clock,
            unlockDao = unlockDao,
            deviceDao = EmptyDeviceDao,
        )
    }

    @After
    fun tearDown() = dataStoreScope.cancel()

    @Test
    fun `REV-07 observeUnlocks hides future unlocks after end of today until that day arrives`() = runTest {
        unlockDao.stored += listOf(
            at(today, 9, 0),
            at(today, 23, 59),
            at(today.plusDays(1), 0, 0),
            at(today.plusDays(1), 10, 0),
        )
        val range = TimeRange(at(today, 0, 0), at(today.plusDays(3), 0, 0), today, today.plusDays(2))
        val repo = repository()

        assertThat(repo.observeUnlocks(range).first()).isEqualTo(2)
        assertThat(unlockDao.lastQuery).isEqualTo(at(today, 0, 0) to at(today.plusDays(1), 0, 0))

        clock.now = at(today.plusDays(1), 1, 0)
        assertThat(repo.observeUnlocks(range).first()).isEqualTo(4)
    }

    @Test
    fun `REV-07 observeUnlocks clamps wholly future range to fromMillis without inverting bounds`() = runTest {
        unlockDao.stored += at(today.plusDays(1), 10, 0)
        val futureRange = TimeRange(
            at(today.plusDays(1), 0, 0),
            at(today.plusDays(2), 0, 0),
            today.plusDays(1),
            today.plusDays(1),
        )

        assertThat(repository().observeUnlocks(futureRange).first()).isEqualTo(0)
        assertThat(unlockDao.lastQuery).isEqualTo(futureRange.fromMillis to futureRange.fromMillis)
    }

    @Test
    fun `REV-07 range queries scan a 2-day day_epoch margin for UTC-12 to UTC+14 coverage`() = runTest {
        val lastDay = today.plusDays(6)
        val range = TimeRange(at(today, 0, 0), at(lastDay.plusDays(1), 0, 0), today, lastDay)
        val repo = repository()

        repo.observeAppUsageInRange(range).first()
        repo.observeTotalInRange(range).first()
        repo.observeSessionsInRange(range).first()

        val expectedEnd = at(today.plusDays(1), 0, 0)
        val expectedFromDay = today.toEpochDay() - 2L
        val expectedToDay = lastDay.toEpochDay() + 2L
        assertThat(sessionDao.recordedQueries).containsExactly(
            QueryArgs(range.fromMillis, expectedEnd, expectedFromDay, expectedToDay),
            QueryArgs(range.fromMillis, expectedEnd, expectedFromDay, expectedToDay),
            QueryArgs(range.fromMillis, expectedEnd, expectedFromDay, expectedToDay),
        )
    }

    @Test
    fun `refresh returns Failed on runtime errors and rethrows CancellationException`() = runTest {
        os.nextError = IllegalStateException("os failure")
        val failed = repository().refresh()
        assertThat(failed).isInstanceOf(IngestResult.Failed::class.java)

        os.nextError = CancellationException("cancelled")
        try {
            repository().refresh()
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // expected
        }
    }

    private fun at(date: LocalDate, hour: Int, minute: Int): Long =
        LocalDateTime.of(date, LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

    private class MutableTimeSource(private val zone: ZoneId, var now: Long) : TimeSource {
        override fun nowMillis() = now
        override fun zone() = zone
    }

    private class FakeOs :
        UsageEventsDataSource,
        UsageAccessChecker,
        InstalledAppsDataSource {
        var nextError: Throwable? = null

        override suspend fun events(fromMillis: Long, toMillis: Long): List<RawUsageEvent> {
            nextError?.let { error ->
                nextError = null
                throw error
            }
            return emptyList()
        }

        override fun hasUsageAccess() = true
        override suspend fun appInfo(packageName: String): InstalledAppInfo? = null
        override suspend fun excludedByDefault(): Set<String> = emptySet()
    }

    private class RecordingUnlockDao : UnlockEventDao {
        val stored = mutableListOf<Long>()
        var lastQuery: Pair<Long, Long>? = null

        override suspend fun insert(events: List<UnlockEventEntity>) = Unit

        override fun observeCount(fromMs: Long, toMs: Long): Flow<Int> {
            lastQuery = fromMs to toMs
            return flowOf(stored.count { it in fromMs until toMs })
        }
    }

    private data class QueryArgs(val fromMs: Long, val toMs: Long, val fromDay: Long, val toDay: Long)

    private class RecordingSessionDao : UsageSessionDao {
        val recordedQueries = mutableListOf<QueryArgs>()

        override suspend fun sessionsStartingFrom(
            cutoffMillis: Long,
            minDayEpoch: Long,
        ): List<UsageSessionEntity> = emptyList()
        override suspend fun countSpanning(cutoffMillis: Long, minDayEpoch: Long) = 0
        override suspend fun deleteStartingFrom(cutoffMillis: Long, minDayEpoch: Long) = Unit
        override suspend fun trimSpanning(cutoffMillis: Long, minDayEpoch: Long) = Unit
        override suspend fun insertRaw(sessions: List<UsageSessionEntity>) = Unit
        override suspend fun markStarts(fromDay: Long, toDay: Long) = Unit
        override suspend fun latestSessionEnd(): Long? = null
        override fun observeFirstDay(allDevices: Boolean, deviceId: String?): Flow<Long?> = flowOf(null)
        override suspend fun dayBounds() = DayBoundsRow(null, null)
        override suspend fun sessionsOfDays(fromDay: Long, toDay: Long) = emptyList<UsageSessionEntity>()
        override suspend fun earliestSessionStart(): Long? = null

        override fun observeAppUsageInRange(
            fromMs: Long,
            toMs: Long,
            fromDay: Long,
            toDay: Long,
            includeExcluded: Boolean,
            allDevices: Boolean,
            deviceId: String?,
        ): Flow<List<AppDayUsageRow>> {
            recordedQueries += QueryArgs(fromMs, toMs, fromDay, toDay)
            return flowOf(emptyList())
        }

        override fun observeTotalInRange(
            fromMs: Long,
            toMs: Long,
            fromDay: Long,
            toDay: Long,
            packageName: String?,
            allDevices: Boolean,
            deviceId: String?,
        ): Flow<RangeTotalRow> {
            recordedQueries += QueryArgs(fromMs, toMs, fromDay, toDay)
            return flowOf(RangeTotalRow(0, 0, 0))
        }

        override fun observeSessionsInRange(
            fromMs: Long,
            toMs: Long,
            fromDay: Long,
            toDay: Long,
            packageName: String?,
            allDevices: Boolean,
            deviceId: String?,
        ): Flow<List<UsageSessionEntity>> {
            recordedQueries += QueryArgs(fromMs, toMs, fromDay, toDay)
            return flowOf(emptyList())
        }
    }

    private object NoopAppDao : AppDao {
        override fun observeApp(packageName: String): Flow<AppEntity?> = flowOf(null)
        override fun observeAll(): Flow<List<AppEntity>> = flowOf(emptyList())
        override suspend fun knownPackages(): List<String> = emptyList()
        override suspend fun all(): List<AppEntity> = emptyList()
        override suspend fun insertIgnore(apps: List<AppEntity>) = Unit
        override suspend fun updateMetadata(
            packageName: String,
            label: String,
            systemCategory: String,
            isInstalled: Boolean,
            excludedByDefault: Boolean,
        ) = Unit
        override suspend fun markUninstalled(packageName: String) = Unit
        override suspend fun setUserExcluded(packageName: String, excluded: Boolean?) = Unit
        override suspend fun setCategory(packageName: String, categoryId: Long?) = Unit
        override suspend fun setCategory(packageNames: List<String>, categoryId: Long?) = Unit
    }

    private object NoopPolicies : IngestionPolicies {
        override suspend fun current(): List<TrackingPolicyEntity> = emptyList()
        override suspend fun addCounted(totals: List<RetainedDailyTotalEntity>, countedUntil: Map<String, Long>) = Unit
    }

    private object EmptyDeviceDao : DeviceDao {
        override suspend fun all(): List<DeviceEntity> = emptyList()
        override fun observeOtherPhones(): Flow<List<DeviceEntity>> = flowOf(emptyList())
    }
}
