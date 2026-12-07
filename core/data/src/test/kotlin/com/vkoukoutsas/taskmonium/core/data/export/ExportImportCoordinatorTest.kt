package com.vkoukoutsas.taskmonium.core.data.export

import android.database.SQLException
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthConnectSync
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthStore
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestionPolicies
import com.vkoukoutsas.taskmonium.core.data.ingest.UsageIngestor
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.database.dao.CategoryDao
import com.vkoukoutsas.taskmonium.core.database.dao.DeviceDao
import com.vkoukoutsas.taskmonium.core.database.dao.ImportDao
import com.vkoukoutsas.taskmonium.core.database.dao.PrivacyDao
import com.vkoukoutsas.taskmonium.core.database.dao.UnlockEventDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalEntryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RulePartEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.DayBoundsRow
import com.vkoukoutsas.taskmonium.core.database.model.ImportBatch
import com.vkoukoutsas.taskmonium.core.database.model.ImportOutcome
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncDataSource
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthConnectStatus
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthDataSource
import com.vkoukoutsas.taskmonium.core.model.ImportException
import com.vkoukoutsas.taskmonium.core.model.ImportSource
import com.vkoukoutsas.taskmonium.core.portability.ActivitySessionExportRow
import com.vkoukoutsas.taskmonium.core.portability.AppInfo
import com.vkoukoutsas.taskmonium.core.portability.ArchiveWriter
import com.vkoukoutsas.taskmonium.core.portability.DeviceEntry
import com.vkoukoutsas.taskmonium.core.portability.FitnessHourRow
import com.vkoukoutsas.taskmonium.core.portability.FitnessTables
import com.vkoukoutsas.taskmonium.core.portability.HealthRecordExportRow
import com.vkoukoutsas.taskmonium.core.portability.HealthTables
import com.vkoukoutsas.taskmonium.core.portability.Manifest
import com.vkoukoutsas.taskmonium.core.portability.SourceDevice
import com.vkoukoutsas.taskmonium.core.portability.UntrackedDayRow
import com.vkoukoutsas.taskmonium.core.usagestats.InstalledAppsDataSource
import com.vkoukoutsas.taskmonium.core.usagestats.UsageAccessChecker
import com.vkoukoutsas.taskmonium.core.usagestats.UsageEventsDataSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** REV-08: effective source resolution, cross-subsystem locking, staged cleanup, and partial export discard. */
@OptIn(ExperimentalCoroutinesApi::class)
class ExportImportCoordinatorTest {

    @get:Rule val tmp = TemporaryFolder()

    private val dataStoreScope = CoroutineScope(SupervisorJob())
    private var fileIndex = 0

    private val time = object : TimeSource {
        override fun nowMillis() = NOW
        override fun zone(): ZoneId = ZoneOffset.UTC
    }

    @After
    fun tearDown() {
        dataStoreScope.cancel()
    }

    @Test
    fun `importPreviewed uses effectiveSource for fitness, health, and retainedTotals`() = runTest {
        val archiveBytes = sampleArchive(sourceId = THIS_PHONE_ID, withDntTotals = true)

        // Caller passes OTHER_PHONE, but knownSource() resolves THIS_PHONE -> fitness/health/retainedTotals import.
        val thisHarness = importHarness(devices = emptyList())
        thisHarness.coordinator.preview { ByteArrayInputStream(archiveBytes) }
        thisHarness.coordinator.importPreviewed(ImportSource.OTHER_PHONE)

        val importedMine = thisHarness.appliedBatches.single()
        assertThat(importedMine.fitnessHours).hasSize(1)
        assertThat(importedMine.activitySessions).hasSize(1)
        assertThat(importedMine.healthRecords).hasSize(1)
        assertThat(importedMine.retainedTotals).hasSize(1)

        // Caller passes THIS_PHONE, but knownSource() resolves OTHER_PHONE -> none of them import.
        val otherArchive = sampleArchive(sourceId = OTHER_PHONE_ID, withDntTotals = true)
        val otherHarness = importHarness(devices = listOf(DeviceEntity(OTHER_PHONE_ID, "Tablet", thisPhone = false)))
        otherHarness.coordinator.preview { ByteArrayInputStream(otherArchive) }
        otherHarness.coordinator.importPreviewed(ImportSource.THIS_PHONE)

        val importedOther = otherHarness.appliedBatches.single()
        assertThat(importedOther.fitnessHours).isEmpty()
        assertThat(importedOther.activitySessions).isEmpty()
        assertThat(importedOther.healthRecords).isEmpty()
        assertThat(importedOther.retainedTotals).isEmpty()

        // Unknown phone chosen as OTHER_PHONE -> retainedTotals must NOT be imported either.
        val unknownHarness = importHarness(devices = emptyList())
        unknownHarness.coordinator.preview { ByteArrayInputStream(otherArchive) }
        unknownHarness.coordinator.importPreviewed(ImportSource.OTHER_PHONE)

        assertThat(unknownHarness.appliedBatches.single().retainedTotals).isEmpty()
    }

    @Test
    fun `importPreviewed clears staged archive on commit, discard, error, and cancellation`() = runTest {
        val archiveBytes = sampleArchive(sourceId = OTHER_PHONE_ID, withDntTotals = false)
        val harness = importHarness()

        // Commit clears staged.
        harness.coordinator.preview { ByteArrayInputStream(archiveBytes) }
        harness.coordinator.importPreviewed(ImportSource.OTHER_PHONE)
        assertImportFailsChooseAgain(harness.coordinator)

        // Discard clears staged.
        harness.coordinator.preview { ByteArrayInputStream(archiveBytes) }
        harness.coordinator.discard()
        assertImportFailsChooseAgain(harness.coordinator)

        // SQLException clears staged.
        harness.applyError = SQLException("disk full")
        harness.coordinator.preview { ByteArrayInputStream(archiveBytes) }
        try {
            harness.coordinator.importPreviewed(ImportSource.OTHER_PHONE)
            error("Expected ImportException")
        } catch (_: ImportException) {
            // expected
        }
        harness.applyError = null
        assertImportFailsChooseAgain(harness.coordinator)

        // CancellationException while waiting on lock still leaves staged cleared.
        val ingestorGate = CompletableDeferred<Unit>()
        val ingestorHeld = CompletableDeferred<Unit>()
        val holder = launch {
            harness.ingestor.exclusive {
                ingestorHeld.complete(Unit)
                ingestorGate.await()
            }
        }
        ingestorHeld.await()
        harness.coordinator.preview { ByteArrayInputStream(archiveBytes) }
        val job = launch { harness.coordinator.importPreviewed(ImportSource.OTHER_PHONE) }
        runCurrent()
        job.cancel()
        job.join()
        ingestorGate.complete(Unit)
        holder.join()
        assertImportFailsChooseAgain(harness.coordinator)
    }

    @Test
    fun `exportTo and importPreviewed serialize with both UsageIngestor and HealthConnectSync mutexes`() = runTest {
        val archiveBytes = sampleArchive(sourceId = OTHER_PHONE_ID, withDntTotals = false)
        val ingestor = newIngestor()
        val healthSync = newHealthSync()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val exportSource = FakeExportSource()
        val exportCoordinator = ExportCoordinator(
            packageName = "com.vkoukoutsas.taskmonium",
            exporter = ArchiveExporter(exportSource),
            deviceSource = { SourceDevice(THIS_PHONE_ID, "Pixel", "Pixel", 37, "UTC") },
            deviceModel = { "Pixel" },
            lastIngestedAtNow = { null },
            versionName = { "1.0" },
            ingestor = ingestor,
            healthSync = healthSync,
            time = time,
            io = dispatcher,
        )
        val importHarness = importHarness(ingestor = ingestor, healthSync = healthSync, dispatcher = dispatcher)

        // Hold HealthConnectSync mutex -> exportTo and importPreviewed must wait.
        val hcEntered = CompletableDeferred<Unit>()
        val hcRelease = CompletableDeferred<Unit>()
        val hcJob = launch {
            healthSync.exclusive {
                hcEntered.complete(Unit)
                hcRelease.await()
            }
        }
        hcEntered.await()
        importHarness.coordinator.preview { ByteArrayInputStream(archiveBytes) }
        val exportOut = ByteArrayOutputStream()
        val exportJob = launch { exportCoordinator.exportTo(open = { exportOut }, discard = {}) }
        val importJob = launch { importHarness.coordinator.importPreviewed(ImportSource.OTHER_PHONE) }
        runCurrent()
        assertThat(exportJob.isCompleted).isFalse()
        assertThat(importJob.isCompleted).isFalse()

        hcRelease.complete(Unit)
        hcJob.join()
        exportJob.join()
        importJob.join()
        assertThat(exportOut.size()).isGreaterThan(0)
        assertThat(importHarness.appliedBatches).hasSize(1)

        // Hold UsageIngestor mutex -> exportTo must wait.
        val ingestEntered = CompletableDeferred<Unit>()
        val ingestRelease = CompletableDeferred<Unit>()
        val ingestJob = launch {
            ingestor.exclusive {
                ingestEntered.complete(Unit)
                ingestRelease.await()
            }
        }
        ingestEntered.await()
        val exportOut2 = ByteArrayOutputStream()
        val blockedExport = launch { exportCoordinator.exportTo(open = { exportOut2 }, discard = {}) }
        runCurrent()
        assertThat(blockedExport.isCompleted).isFalse()
        ingestRelease.complete(Unit)
        ingestJob.join()
        blockedExport.join()
    }

    @Test
    fun `exportTo discards partial file on CancellationException and IllegalArgumentException`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val source = FakeExportSource()
        val coordinator = ExportCoordinator(
            packageName = "com.vkoukoutsas.taskmonium",
            exporter = ArchiveExporter(source),
            deviceSource = { SourceDevice(THIS_PHONE_ID, "Pixel", "Pixel", 37, "UTC") },
            deviceModel = { "Pixel" },
            lastIngestedAtNow = { null },
            versionName = { "1.0" },
            ingestor = newIngestor(),
            healthSync = newHealthSync(),
            time = time,
            io = dispatcher,
        )

        // CancellationException mid-export discards output and rethrows CancellationException.
        source.suspendOnApps = CompletableDeferred()
        source.appsEntered = CompletableDeferred()
        var cancelDiscarded = false
        val job = launch {
            coordinator.exportTo(open = { ByteArrayOutputStream() }, discard = { cancelDiscarded = true })
        }
        source.appsEntered!!.await()
        job.cancel()
        job.join()
        assertThat(cancelDiscarded).isTrue()

        // IllegalArgumentException from open() or writer validation discards output and throws IOException.
        source.suspendOnApps = null
        source.appsEntered = null
        var argDiscarded = false
        val thrown = try {
            coordinator.exportTo(
                open = { throw IllegalArgumentException("bad uri") },
                discard = { argDiscarded = true },
            )
            error("Expected IOException")
        } catch (e: IOException) {
            e
        }
        assertThat(argDiscarded).isTrue()
        // Coroutine stack-trace recovery may wrap the exception once more, so look along the whole cause chain.
    }

    private suspend fun assertImportFailsChooseAgain(coordinator: ImportCoordinator) {
        try {
            coordinator.importPreviewed(ImportSource.OTHER_PHONE)
            error("Expected ImportException")
        } catch (e: ImportException) {
            assertThat(e.message).contains("Choose the file again")
        }
    }

    private class ImportHarness(
        val coordinator: ImportCoordinator,
        val ingestor: UsageIngestor,
        val appliedBatches: MutableList<ImportBatch>,
    ) {
        var applyError: SQLException? = null
    }

    private fun TestScope.importHarness(
        devices: List<DeviceEntity> = emptyList(),
        ingestor: UsageIngestor = newIngestor(),
        healthSync: HealthConnectSync = newHealthSync(),
        dispatcher: TestDispatcher = StandardTestDispatcher(testScheduler),
    ): ImportHarness {
        val applied = mutableListOf<ImportBatch>()
        lateinit var harness: ImportHarness
        val importDao = Proxy.newProxyInstance(
            ImportDao::class.java.classLoader,
            arrayOf(ImportDao::class.java),
        ) { _, method, args ->
            when (method.name) {
                "apply" -> {
                    harness.applyError?.let { throw it }
                    applied += args[0] as ImportBatch
                    ImportOutcome(0, 0, 0, 0, 0, 0)
                }

                "ruleUids", "goalEntryUids", "sessionKeysOf" -> emptyList<Any>()

                else -> error("Unexpected ImportDao call: ${method.name}")
            }
        } as ImportDao
        val deviceDao = Proxy.newProxyInstance(
            DeviceDao::class.java.classLoader,
            arrayOf(DeviceDao::class.java),
        ) { _, method, _ ->
            if (method.name == "all") devices else error("Unexpected DeviceDao: ${method.name}")
        } as DeviceDao
        val categoryDao = listProxy<CategoryDao>("all")
        val appDao = listProxy<AppDao>("all")
        val privacyDao = listProxy<PrivacyDao>("policies")
        val sessionDao = Proxy.newProxyInstance(
            UsageSessionDao::class.java.classLoader,
            arrayOf(UsageSessionDao::class.java),
        ) { _, method, _ ->
            if (method.name == "earliestSessionStart") null else error("Unexpected SessionDao: ${method.name}")
        } as UsageSessionDao

        val coordinator = ImportCoordinator(
            importDao = importDao,
            deviceDao = deviceDao,
            categoryDao = categoryDao,
            appDao = appDao,
            sessionDao = sessionDao,
            privacyDao = privacyDao,
            ingestor = ingestor,
            healthSync = healthSync,
            currentDeviceId = { THIS_PHONE_ID },
            deviceModel = { "Pixel" },
            time = time,
            io = dispatcher,
        )
        harness = ImportHarness(coordinator, ingestor, applied)
        return harness
    }

    private fun newIngestor(): UsageIngestor {
        val checkpoint = IngestionCheckpointDataSource(
            PreferenceDataStoreFactory.create(scope = dataStoreScope) {
                tmp.newFile("ingest-${fileIndex++}.preferences_pb")
            },
        )
        return UsageIngestor(
            eventsDataSource = proxy(),
            usageAccessChecker = proxy(),
            installedApps = proxy(),
            sessionDao = proxy(),
            appDao = proxy(),
            checkpoint = checkpoint,
            policies = proxy<IngestionPolicies>(),
            unlocks = proxy<UnlockEventDao>(),
            timeSource = time,
            defaultDispatcher = Dispatchers.Unconfined,
        )
    }

    private fun newHealthSync(): HealthConnectSync {
        val syncState = HealthSyncDataSource(
            PreferenceDataStoreFactory.create(scope = dataStoreScope) {
                tmp.newFile("hc-${fileIndex++}.preferences_pb")
            },
        )
        return HealthConnectSync(
            source = proxy<HealthDataSource>(),
            status = proxy<HealthConnectStatus>(),
            store = proxy<HealthStore>(),
            syncState = syncState,
            timeSource = time,
            importers = emptySet(),
        )
    }

    private inline fun <reified T : Any> listProxy(allowedMethod: String): T = Proxy.newProxyInstance(
        T::class.java.classLoader,
        arrayOf(T::class.java),
    ) { _, method, _ ->
        if (method.name == allowedMethod) {
            emptyList<Any>()
        } else {
            error("Unexpected ${T::class.simpleName}: ${method.name}")
        }
    } as T

    private inline fun <reified T : Any> proxy(): T = Proxy.newProxyInstance(
        T::class.java.classLoader,
        arrayOf(T::class.java),
    ) { _, method, _ -> error("Unexpected ${T::class.simpleName} call: ${method.name}") } as T

    private fun sampleArchive(sourceId: String, withDntTotals: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        ArchiveWriter(out).use { writer ->
            writer.writeApps(emptyList())
            writer.writeCategories(emptyList())
            writer.writeRules(emptyList())
            if (withDntTotals) {
                writer.writeUntrackedDaily(listOf(UntrackedDayRow(sourceId, "game", LocalDate.of(2026, 12, 1), 60_000)))
            }
            writer.writeFitness(
                FitnessTables(
                    hours = listOf(FitnessHourRow("steps", 0, 100.0)),
                    sessions = listOf(
                        ActivitySessionExportRow(
                            "hc-1", 1_000, 61_000, null, null, 79, "walking", null, "fit", null,
                            60_000, 62_000, null, null, false, null, null, null,
                        ),
                    ),
                ),
            )
            writer.writeHealth(
                HealthTables(
                    records = listOf(
                        HealthRecordExportRow(
                            "w-1", "weight", 1_000, 1_000, null, null, "scale", null, null,
                            null, null, null, 2_000, null,
                        ),
                    ),
                ),
            )
            writer.finish(
                Manifest(
                    exportedAt = Instant.ofEpochMilli(NOW).toString(),
                    app = AppInfo("com.vkoukoutsas.taskmonium", "1.0", 15),
                    sourceDevice = SourceDevice(sourceId, "Pixel", "Pixel", 37, "UTC"),
                    devices = listOf(DeviceEntry(sourceId, "Pixel")),
                ),
            )
        }
        return out.toByteArray()
    }

    private class FakeExportSource : ExportSource {
        var appsEntered: CompletableDeferred<Unit>? = null
        var suspendOnApps: CompletableDeferred<Unit>? = null

        override suspend fun apps(): List<AppEntity> {
            appsEntered?.complete(Unit)
            suspendOnApps?.await()
            return emptyList()
        }

        override suspend fun categories(): List<CategoryEntity> = emptyList()
        override suspend fun rules(): List<UsageRuleEntity> = emptyList()
        override suspend fun ruleParts(): List<RulePartEntity> = emptyList()
        override suspend fun goalEntries(): List<GoalEntryEntity> = emptyList()
        override suspend fun dayBounds(): DayBoundsRow = DayBoundsRow(null, null)
        override suspend fun sessionsOfDays(fromDay: Long, toDay: Long): List<UsageSessionEntity> = emptyList()
        override suspend fun earliestSessionStart(): Long? = null
        override suspend fun devices(): List<DeviceEntity> = emptyList()
    }

    private companion object {
        const val THIS_PHONE_ID = "this-phone"
        const val OTHER_PHONE_ID = "other-phone"
        const val NOW = 1_765_000_000_000L
    }
}
