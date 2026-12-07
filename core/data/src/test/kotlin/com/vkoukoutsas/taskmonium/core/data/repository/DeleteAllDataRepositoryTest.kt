package com.vkoukoutsas.taskmonium.core.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.SensitiveHealthDatabase
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseFiles
import com.vkoukoutsas.taskmonium.core.datastore.AutoBackupDataSource
import com.vkoukoutsas.taskmonium.core.datastore.GoalResultsDataSource
import com.vkoukoutsas.taskmonium.core.datastore.GoalSeenDataSource
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncDataSource
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.datastore.NotificationLogDataSource
import com.vkoukoutsas.taskmonium.core.datastore.UserPreferencesDataSource
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.LastSeenProgress
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.UsageRetention
import com.vkoukoutsas.taskmonium.core.model.UserPreferences
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDate

class DeleteAllDataRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    private val dataStoreScope = CoroutineScope(SupervisorJob())
    private lateinit var storage: FakeDeleteAllDataStorage
    private lateinit var userPrefsStore: DataStore<Preferences>
    private lateinit var ingestionStore: DataStore<Preferences>
    private lateinit var healthSyncStore: DataStore<Preferences>
    private lateinit var notificationStore: DataStore<Preferences>
    private lateinit var autoBackupStore: DataStore<Preferences>
    private val ingestionMutex = Mutex()
    private val healthSyncMutex = Mutex()

    @Before
    fun setUp() {
        val dbDir = tmp.newFolder("databases")
        val noBackupDir = tmp.newFolder("no_backup")
        val cacheDir = tmp.newFolder("cache")
        storage = FakeDeleteAllDataStorage(
            mainDatabaseFile = File(dbDir, DatabaseFiles.NAME),
            sensitiveDatabaseFile = File(dbDir, SensitiveHealthDatabase.NAME),
            copiesDir = File(noBackupDir, "db-copies").apply { mkdirs() },
            cacheDir = cacheDir,
            deviceIdFile = File(noBackupDir, "export-device-id"),
        )
        userPrefsStore = createStore("user_prefs.preferences_pb")
        ingestionStore = createStore("ingestion.preferences_pb")
        healthSyncStore = createStore("health_sync.preferences_pb")
        notificationStore = createStore("notifications.preferences_pb")
        autoBackupStore = createStore("auto_backup.preferences_pb")
    }

    @After
    fun tearDown() {
        dataStoreScope.cancel()
    }

    private fun createStore(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = dataStoreScope) { tmp.newFile(name) }

    private fun coordinator(dispatcher: CoroutineDispatcher): DeleteAllDataCoordinator = DeleteAllDataCoordinator(
        storage = storage,
        dataStores = listOf(userPrefsStore, ingestionStore, healthSyncStore, notificationStore, autoBackupStore),
        runExclusiveIngestion = { block -> ingestionMutex.withLock { block() } },
        runExclusiveHealthSync = { block -> healthSyncMutex.withLock { block() } },
        io = dispatcher,
    )

    @Test
    @Suppress("LongMethod") // one scenario
    fun `deleteAllData wipes both DBs, all DataStores, safety copies, staged files, and cancels work`() = runTest {
        val userPrefs = UserPreferencesDataSource(userPrefsStore)
        val goalResults = GoalResultsDataSource(userPrefsStore)
        val goalSeen = GoalSeenDataSource(userPrefsStore)
        val ingestion = IngestionCheckpointDataSource(ingestionStore)
        val healthSync = HealthSyncDataSource(healthSyncStore)
        val notifications = NotificationLogDataSource(notificationStore)
        val autoBackup = AutoBackupDataSource(autoBackupStore)

        // Populate every DataStore and source.
        userPrefs.setOnboardingCompleted()
        userPrefs.setThemeMode(ThemeMode.DARK)
        userPrefs.setDynamicColor(false)
        userPrefs.setWeekStart(WeekStart.LOCALE)
        userPrefs.setDefaultPeriodKind(PeriodKind.WEEK)
        userPrefs.setFitnessEnabled(false)
        userPrefs.setCelebrateFitnessGoals(false)
        userPrefs.setUsageRetention(UsageRetention.DAYS_90)
        userPrefs.setDeviceFilter(DeviceFilter.AllDevices)
        userPrefs.setCategoriesSeeded()
        userPrefs.setRuleOrder(listOf("r1", "r2"))
        userPrefs.setNotificationPermissionAsked()

        goalResults.setFinalThroughDay(EPOCH_DAY)
        goalResults.startRecalculation()
        goalSeen.setLastSeenHero(LastSeenProgress("r1", LocalDate.ofEpochDay(EPOCH_DAY), USED_MS))
        ingestion.recordSuccess(TIMESTAMP_MS, protectedUntil = TIMESTAMP_MS)
        healthSync.startImport(setOf("steps"))
        healthSync.recordSync(TIMESTAMP_MS, failed = false)
        healthSync.setChangesToken("tok-1", setOf("steps"))
        healthSync.setDisconnected(TIMESTAMP_MS)
        notifications.markSent(listOf("rule|warn|1"), LocalDate.ofEpochDay(EPOCH_DAY))
        autoBackup.setFolder("content://tree/backup", "Backups")

        // Populate both DBs + sidecars, safety copies, staged restore files, temp files, device id.
        populateDbWithSidecars(storage.mainDatabaseFile)
        File(storage.mainDatabaseFile.path + ".restoring").writeText("restoring")
        populateDbWithSidecars(storage.sensitiveDatabaseFile)
        val upgradeCopy = File(storage.copiesDir, "before-upgrade-v14-20261201-100000.db").apply { writeText("copy") }
        File(upgradeCopy.path + "-wal").writeText("copy-wal")
        val damagedCopy = File(storage.copiesDir, "damaged-20261201-100000.db").apply { writeText("damaged") }
        val stagedRestore = File(storage.cacheDir, "restore-staged.db").apply { writeText("staged") }
        File(stagedRestore.path + "-wal").writeText("staged-wal")
        File(stagedRestore.path + "-shm").writeText("staged-shm")
        val tempBackup = File(storage.cacheDir, "backup-123.db").apply { writeText("tmp") }
        val tempAutoBackup = File(storage.cacheDir, "auto-backup-123.db").apply { writeText("auto-tmp") }
        storage.deviceIdFile.writeText("device-uuid")

        coordinator(StandardTestDispatcher(testScheduler)).deleteAllData()

        // Verify databases cleared, closed, and files + sidecars deleted.
        assertThat(storage.events).containsAtLeast(
            "cancelWork",
            "releaseAutoBackupFolder",
            "revokeHealthConnectPermissions",
            "clearMainDb",
            "deleteDb:${DatabaseFiles.NAME}",
            "clearSensitiveDb",
            "deleteDb:${SensitiveHealthDatabase.NAME}",
            "clearDiagnostics",
        )
        assertDbAndSidecarsDeleted(storage.mainDatabaseFile)
        assertThat(File(storage.mainDatabaseFile.path + ".restoring").exists()).isFalse()
        assertDbAndSidecarsDeleted(storage.sensitiveDatabaseFile)

        // Verify safety copies, staged restore files, temp files, and device id deleted.
        assertThat(upgradeCopy.exists()).isFalse()
        assertThat(File(upgradeCopy.path + "-wal").exists()).isFalse()
        assertThat(damagedCopy.exists()).isFalse()
        assertThat(storage.copiesDir.exists()).isFalse()
        assertDbAndSidecarsDeleted(stagedRestore)
        assertThat(tempBackup.exists()).isFalse()
        assertThat(tempAutoBackup.exists()).isFalse()
        assertThat(storage.deviceIdFile.exists()).isFalse()

        // Verify all DataStores reset cleanly, including hasCompletedOnboarding = false.
        assertThat(userPrefs.userPreferences.first()).isEqualTo(UserPreferences())
        assertThat(userPrefs.userPreferences.first().hasCompletedOnboarding).isFalse()
        assertThat(userPrefs.categoriesSeeded.first()).isFalse()
        assertThat(userPrefs.ruleOrder.first()).isEmpty()
        assertThat(userPrefs.notificationPermissionAsked.first()).isFalse()
        assertThat(goalResults.finalThroughDay.first()).isNull()
        assertThat(goalResults.recalculating.first()).isFalse()
        assertThat(goalSeen.lastSeenHero.first()).isNull()
        assertThat(ingestion.lastIngestedAtNow()).isNull()
        assertThat(ingestion.protectedUntilNow()).isNull()
        val clearedHc = healthSync.current()
        assertThat(clearedHc.importingItems).isEmpty()
        assertThat(clearedHc.lastSyncAt).isNull()
        assertThat(clearedHc.changesToken).isNull()
        assertThat(clearedHc.disconnectedAt).isNull()
        assertThat(notifications.sentKeys()).isEmpty()
        assertThat(autoBackup.current().folderUri).isNull()
        assertThat(autoBackup.current().folderName).isNull()
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `deleteAllData cancels work first, then serializes with ingestion and HC locks`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.mainDatabaseFile.writeText("live")

        val ingestionRunning = CompletableDeferred<Unit>()
        val releaseIngestion = CompletableDeferred<Unit>()
        val ingestionJob = async {
            ingestionMutex.withLock {
                ingestionRunning.complete(Unit)
                releaseIngestion.await()
            }
        }
        ingestionRunning.await()

        val hcRunning = CompletableDeferred<Unit>()
        val releaseHc = CompletableDeferred<Unit>()
        val hcJob = async {
            healthSyncMutex.withLock {
                hcRunning.complete(Unit)
                releaseHc.await()
            }
        }
        hcRunning.await()

        val wipeJob = async { repo.deleteAllData() }
        runCurrent()

        // Pre-lock work cancellation ran, but destructive wipe waits for ingestion lock.
        assertThat(storage.events).containsExactly("cancelWork")
        assertThat(storage.mainDatabaseFile.exists()).isTrue()

        releaseIngestion.complete(Unit)
        ingestionJob.await()
        runCurrent()
        // Still waiting on Health Connect lock.
        assertThat(storage.events).containsExactly("cancelWork")
        assertThat(storage.mainDatabaseFile.exists()).isTrue()

        releaseHc.complete(Unit)
        hcJob.await()
        wipeJob.await()

        assertThat(storage.events).containsExactly(
            "cancelWork",
            "cancelWork",
            "releaseAutoBackupFolder",
            "revokeHealthConnectPermissions",
            "clearMainDb",
            "deleteDb:${DatabaseFiles.NAME}",
            "clearSensitiveDb",
            "deleteDb:${SensitiveHealthDatabase.NAME}",
            "clearDiagnostics",
            "cancelWork",
        ).inOrder()
        assertThat(storage.mainDatabaseFile.exists()).isFalse()
    }

    @Test
    fun `deleteAllData still deletes database files on disk if table clear throws`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        populateDbWithSidecars(storage.mainDatabaseFile)
        storage.clearMainDbError = IOException("corrupt header")

        try {
            repo.deleteAllData()
            fail("Expected IOException")
        } catch (expected: IOException) {
            assertThat(expected.message).isEqualTo("corrupt header")
        }

        assertDbAndSidecarsDeleted(storage.mainDatabaseFile)
        assertThat(storage.events).contains("deleteDb:${DatabaseFiles.NAME}")
    }

    private fun populateDbWithSidecars(file: File) {
        file.writeText("sqlite-db")
        SIDE_FILES.forEach { suffix -> File(file.path + suffix).writeText("sidecar-$suffix") }
    }

    private fun assertDbAndSidecarsDeleted(file: File) {
        assertThat(file.exists()).isFalse()
        SIDE_FILES.forEach { suffix -> assertThat(File(file.path + suffix).exists()).isFalse() }
    }

    private class FakeDeleteAllDataStorage(
        override val mainDatabaseFile: File,
        override val sensitiveDatabaseFile: File,
        override val copiesDir: File,
        override val cacheDir: File,
        override val deviceIdFile: File,
    ) : DeleteAllDataStorage {
        val events = mutableListOf<String>()
        var clearMainDbError: Throwable? = null

        override suspend fun releaseAutoBackupFolder() {
            events += "releaseAutoBackupFolder"
        }

        override suspend fun revokeHealthConnectPermissions() {
            events += "revokeHealthConnectPermissions"
        }

        override suspend fun cancelScheduledWork() {
            events += "cancelWork"
        }

        override suspend fun clearMainDatabaseTables() {
            events += "clearMainDb"
            clearMainDbError?.let { throw it }
        }

        override suspend fun clearSensitiveDatabaseTables() {
            events += "clearSensitiveDb"
        }

        override fun deleteDatabase(name: String) {
            events += "deleteDb:$name"
        }

        override suspend fun clearDiagnostics() {
            events += "clearDiagnostics"
        }
    }

    private companion object {
        const val EPOCH_DAY = 20_000L
        const val USED_MS = 900_000L
        const val TIMESTAMP_MS = 1_765_000_000_000L
        val SIDE_FILES = listOf("-wal", "-shm", "-journal")
    }
}
