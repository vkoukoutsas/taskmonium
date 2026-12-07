package com.vkoukoutsas.taskmonium.core.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.data.diagnostics.DiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthConnectSync
import com.vkoukoutsas.taskmonium.core.data.ingest.UsageIngestor
import com.vkoukoutsas.taskmonium.core.database.SensitiveHealthDatabase
import com.vkoukoutsas.taskmonium.core.database.TaskmoniumDatabase
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseFiles
import com.vkoukoutsas.taskmonium.core.datastore.di.AutoBackupPrefs
import com.vkoukoutsas.taskmonium.core.datastore.di.HealthSyncPrefs
import com.vkoukoutsas.taskmonium.core.datastore.di.IngestionPrefs
import com.vkoukoutsas.taskmonium.core.datastore.di.NotificationPrefs
import com.vkoukoutsas.taskmonium.core.datastore.di.UserPrefs
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthConnectStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Cancels all scheduled/running WorkManager jobs and clears work-schedule bookkeeping; implemented by `core:work`. */
interface WorkScheduleCanceller {
    suspend fun cancelAll()
}

/**
 * SEC-03 / D-3: complete on-device data wipe. Removes both databases, all DataStores, safety copies, staged restore
 * files, diagnostics, and scheduled background work so the next process start begins cleanly at Onboarding.
 */
interface DeleteAllDataRepository {
    suspend fun deleteAllData()
}

@Singleton
@Suppress("LongParameterList") // Hilt dependencies wired into the wipe storage adapter and coordinator
internal class LocalDeleteAllDataRepository @Inject constructor(
    @ApplicationContext context: Context,
    mainDb: TaskmoniumDatabase,
    sensitiveDb: SensitiveHealthDatabase,
    @UserPrefs userPrefs: DataStore<Preferences>,
    @IngestionPrefs ingestionPrefs: DataStore<Preferences>,
    @HealthSyncPrefs healthSyncPrefs: DataStore<Preferences>,
    @NotificationPrefs notificationPrefs: DataStore<Preferences>,
    @AutoBackupPrefs autoBackupPrefs: DataStore<Preferences>,
    ingestor: UsageIngestor,
    healthConnectSync: HealthConnectSync,
    healthStatus: HealthConnectStatus,
    autoBackup: AutoBackupRepository,
    diagnostics: DiagnosticsRepository,
    workCanceller: WorkScheduleCanceller,
    @Dispatcher(AppDispatchers.IO) io: CoroutineDispatcher,
) : DeleteAllDataRepository {

    private val coordinator = DeleteAllDataCoordinator(
        storage = AndroidDeleteAllDataStorage(
            context = context,
            mainDb = mainDb,
            sensitiveDb = sensitiveDb,
            healthStatus = healthStatus,
            autoBackup = autoBackup,
            diagnostics = diagnostics,
            workCanceller = workCanceller,
        ),
        dataStores = listOf(userPrefs, ingestionPrefs, healthSyncPrefs, notificationPrefs, autoBackupPrefs),
        runExclusiveIngestion = { block -> ingestor.exclusive(block) },
        runExclusiveHealthSync = { block -> healthConnectSync.exclusive(block) },
        io = io,
    )

    override suspend fun deleteAllData() = coordinator.deleteAllData()
}

internal interface DeleteAllDataStorage {
    val mainDatabaseFile: File
    val sensitiveDatabaseFile: File
    val copiesDir: File
    val cacheDir: File
    val deviceIdFile: File

    suspend fun releaseAutoBackupFolder()
    suspend fun revokeHealthConnectPermissions()
    suspend fun cancelScheduledWork()
    suspend fun clearMainDatabaseTables()
    suspend fun clearSensitiveDatabaseTables()
    fun deleteDatabase(name: String)
    suspend fun clearDiagnostics()
}

internal class DeleteAllDataCoordinator(
    private val storage: DeleteAllDataStorage,
    private val dataStores: List<DataStore<Preferences>>,
    private val runExclusiveIngestion: suspend (suspend () -> Unit) -> Unit,
    private val runExclusiveHealthSync: suspend (suspend () -> Unit) -> Unit,
    private val io: CoroutineDispatcher,
) {
    suspend fun deleteAllData() = withContext(io) {
        // Stop pending/running workers before taking the locks so an active run yields quickly.
        storage.cancelScheduledWork()
        runExclusiveIngestion {
            runExclusiveHealthSync {
                // Cancel again inside the locks in case a worker re-scheduled while we waited.
                storage.cancelScheduledWork()
                storage.releaseAutoBackupFolder()
                storage.revokeHealthConnectPermissions()
                wipeDatabase(storage.mainDatabaseFile, DatabaseFiles.NAME) {
                    storage.clearMainDatabaseTables()
                }
                wipeDatabase(storage.sensitiveDatabaseFile, SensitiveHealthDatabase.NAME) {
                    storage.clearSensitiveDatabaseTables()
                }
                dataStores.forEach { store -> store.edit { it.clear() } }
                deleteSafetyCopiesAndArtifacts()
                // Re-clear work_schedule after DB wipe in case RuleCheckScheduler reacted to empty rules.
                storage.cancelScheduledWork()
            }
        }
    }

    private suspend fun wipeDatabase(
        dbFile: File,
        name: String,
        clearTablesAndClose: suspend () -> Unit,
    ) {
        try {
            clearTablesAndClose()
        } finally {
            deleteWithSideFiles(dbFile)
            File(dbFile.path + RESTORING_SUFFIX).delete()
            storage.deleteDatabase(name)
        }
    }

    private suspend fun deleteSafetyCopiesAndArtifacts() {
        storage.copiesDir.listFiles().orEmpty().forEach { it.deleteRecursively() }
        storage.copiesDir.delete()
        deleteWithSideFiles(File(storage.cacheDir, STAGED_RESTORE_NAME))
        storage.cacheDir.listFiles { f ->
            f.isFile && (f.name.startsWith(BACKUP_TEMP_PREFIX) || f.name.startsWith(AUTO_BACKUP_TEMP_PREFIX))
        }.orEmpty().forEach { it.delete() }
        storage.deviceIdFile.delete()
        storage.clearDiagnostics()
    }

    private fun deleteWithSideFiles(file: File) {
        file.delete()
        SIDE_FILES.forEach { suffix -> File(file.path + suffix).delete() }
    }

    private companion object {
        const val STAGED_RESTORE_NAME = "restore-staged.db"
        const val RESTORING_SUFFIX = ".restoring"
        const val BACKUP_TEMP_PREFIX = "backup-"
        const val AUTO_BACKUP_TEMP_PREFIX = "auto-backup-"
        val SIDE_FILES = listOf("-wal", "-shm", "-journal")
    }
}

@Suppress("LongParameterList", "TooManyFunctions") // Android/Room/DataStore adapter for DeleteAllDataStorage
private class AndroidDeleteAllDataStorage(
    private val context: Context,
    private val mainDb: TaskmoniumDatabase,
    private val sensitiveDb: SensitiveHealthDatabase,
    private val healthStatus: HealthConnectStatus,
    private val autoBackup: AutoBackupRepository,
    private val diagnostics: DiagnosticsRepository,
    private val workCanceller: WorkScheduleCanceller,
) : DeleteAllDataStorage {

    override val mainDatabaseFile: File get() = DatabaseFiles.databaseFile(context)

    override val sensitiveDatabaseFile: File get() = context.getDatabasePath(SensitiveHealthDatabase.NAME)

    override val copiesDir: File get() = File(context.noBackupFilesDir, COPIES_DIR_NAME)

    override val cacheDir: File get() = context.cacheDir

    override val deviceIdFile: File get() = File(context.noBackupFilesDir, DEVICE_ID_FILE)

    override suspend fun releaseAutoBackupFolder() {
        autoBackup.setFolder(null)
    }

    override suspend fun revokeHealthConnectPermissions() {
        runCatching { healthStatus.revokeAll() }.onFailure { if (it is CancellationException) throw it }
    }

    override suspend fun cancelScheduledWork() = workCanceller.cancelAll()

    override suspend fun clearMainDatabaseTables() = wipeRoomDatabase(mainDb)

    override suspend fun clearSensitiveDatabaseTables() = wipeRoomDatabase(sensitiveDb)

    override fun deleteDatabase(name: String) {
        context.deleteDatabase(name)
    }

    override suspend fun clearDiagnostics() = diagnostics.clear()

    private fun wipeRoomDatabase(database: RoomDatabase) {
        try {
            val writable = database.openHelper.writableDatabase
            writable.query("PRAGMA secure_delete = ON").use { it.moveToFirst() }
            database.clearAllTables()
            checkpointWal(writable)
        } finally {
            database.close()
        }
    }

    private fun checkpointWal(db: SupportSQLiteDatabase) {
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
    }

    private companion object {
        const val COPIES_DIR_NAME = "db-copies"
        const val DEVICE_ID_FILE = "export-device-id"
    }
}
