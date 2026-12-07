package com.vkoukoutsas.taskmonium.core.data.repository

import android.content.Context
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthConnectSync
import com.vkoukoutsas.taskmonium.core.data.ingest.UsageIngestor
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseFiles
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseMaintenance
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncDataSource
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.BackupCheck
import com.vkoukoutsas.taskmonium.core.model.BackupSummary
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopy
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopyKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * D-2 (RES-08 B): an exact copy of the database that the user keeps where they choose, and the way back.
 *
 * A backup is the database written with `VACUUM INTO`: one consistent SQLite file with every table (history, goals,
 * the goal log, categories, hidden apps, fitness). App settings (theme, week start) live in DataStore and are not part
 * of it. Restoring keeps the current data as a copy on this phone first, then replaces the file; the caller restarts
 * the app so every open query sees the new file. The open export format (EXPORT_FORMAT.md) is ExportRepository.
 */
interface DatabaseBackupRepository {
    /** Copies kept on this phone (before an upgrade, damaged, before a restore), newest first. */
    val copies: Flow<List<DatabaseCopy>>

    /** Database size with its write-ahead log, in bytes. */
    fun databaseSizeBytes(): Long

    /** Writes a backup to [uri] (from the system file picker). Returns its size. Throws [IOException]. */
    suspend fun backUpTo(uri: Uri): Long

    /** Writes the kept copy [name] to [uri]. Throws [IOException]. */
    suspend fun saveCopyTo(name: String, uri: Uri)

    /** Reads the file at [uri] and checks it can be restored. It stays staged for [restoreChecked]. */
    suspend fun check(uri: Uri): BackupCheck

    /** Same as [check] for a copy kept on this phone. */
    suspend fun checkCopy(name: String): BackupCheck

    /** Deletes any staged restore file and its sidecars. */
    suspend fun discardStaged()

    /**
     * Replaces the database with the last file that passed [check]. The current data is kept as a copy first; if that
     * fails nothing changes and [IOException] is thrown. After this the database is closed: restart the app.
     */
    suspend fun restoreChecked()
}

@Singleton
internal class LocalDatabaseBackupRepository @Inject constructor(
    @ApplicationContext context: Context,
    database: DatabaseMaintenance,
    checkpoint: IngestionCheckpointDataSource,
    healthSync: HealthSyncDataSource,
    healthConnectSync: HealthConnectSync,
    ingestor: UsageIngestor,
    @Dispatcher(AppDispatchers.IO) private val io: CoroutineDispatcher,
) : DatabaseBackupRepository {

    private val coordinator = DatabaseBackupCoordinator(
        storage = AndroidBackupStorage(context, database),
        checkpoint = checkpoint,
        resetHealthImport = healthSync::resetImport,
        runExclusiveIngestion = { block -> ingestor.exclusive(block) },
        runExclusiveHealthSync = { block -> healthConnectSync.exclusive(block) },
        io = io,
    )

    override val copies: Flow<List<DatabaseCopy>> = coordinator.copies

    override fun databaseSizeBytes(): Long = coordinator.databaseSizeBytes()

    override suspend fun backUpTo(uri: Uri): Long = coordinator.backUpTo(uri.toString())

    override suspend fun saveCopyTo(name: String, uri: Uri) = coordinator.saveCopyTo(name, uri.toString())

    override suspend fun check(uri: Uri): BackupCheck = coordinator.check(uri.toString())

    override suspend fun checkCopy(name: String): BackupCheck = coordinator.checkCopy(name)

    override suspend fun discardStaged() = coordinator.discardStaged()

    override suspend fun restoreChecked(): Unit = coordinator.restoreChecked()
}

@Suppress("TooManyFunctions") // cohesive lifecycle for backup, staged inspection, discard, and restore
internal class DatabaseBackupCoordinator(
    private val storage: BackupStorage,
    private val checkpoint: IngestionCheckpointDataSource,
    private val resetHealthImport: suspend () -> Unit,
    private val runExclusiveIngestion: suspend (suspend () -> Unit) -> Unit,
    private val runExclusiveHealthSync: suspend (suspend () -> Unit) -> Unit,
    private val io: CoroutineDispatcher,
    private val maxBackupBytes: Long = MAX_BACKUP_BYTES,
) {
    private val changes = MutableStateFlow(0)
    private val stagingMutex = Mutex()

    val copies: Flow<List<DatabaseCopy>> =
        changes.map { storage.listCopies() }.flowOn(io)

    fun databaseSizeBytes(): Long = storage.databaseSizeBytes()

    suspend fun backUpTo(uri: String): Long = withContext(io) {
        val temp = File(storage.cacheDir, "backup-${System.nanoTime()}.db")
        try {
            storage.vacuumInto(temp)
            write(temp, uri)
            temp.length()
        } finally {
            temp.delete()
        }
    }

    suspend fun saveCopyTo(name: String, uri: String) = withContext(io) {
        val file = storage.copyFile(name) ?: throw IOException("That copy no longer exists.")
        write(file, uri)
    }

    suspend fun check(uri: String): BackupCheck = withContext(io) {
        stagingMutex.withLock {
            val staged = stagedFile()
            deleteStaged()
            var keepStaged = false
            try {
                copyUriWithCap(uri, staged)
                val result = inspect(staged)
                keepStaged = result is BackupCheck.Valid
                result
            } catch (_: BackupTooLargeException) {
                BackupCheck.Invalid(TOO_LARGE)
            } catch (_: IOException) {
                BackupCheck.Invalid(UNREADABLE)
            } catch (_: SecurityException) {
                BackupCheck.Invalid(UNREADABLE)
            } finally {
                if (!keepStaged) deleteStaged()
            }
        }
    }

    @Suppress("ReturnCount") // missing copy, oversized copy, and checked result
    suspend fun checkCopy(name: String): BackupCheck = withContext(io) {
        stagingMutex.withLock {
            deleteStaged()
            val file = storage.copyFile(name)
                ?: return@withLock BackupCheck.Invalid("That copy no longer exists.")
            if (file.length() > maxBackupBytes) {
                return@withLock BackupCheck.Invalid(TOO_LARGE)
            }
            val staged = stagedFile()
            var keepStaged = false
            try {
                storage.copyFile(file, staged)
                val wal = File(file.path + "-wal")
                if (wal.isFile) storage.copyFile(wal, File(staged.path + "-wal"))
                val result = inspect(staged)
                keepStaged = result is BackupCheck.Valid
                result
            } catch (_: IOException) {
                BackupCheck.Invalid(UNREADABLE)
            } catch (_: SecurityException) {
                BackupCheck.Invalid(UNREADABLE)
            } finally {
                if (!keepStaged) deleteStaged()
            }
        }
    }

    suspend fun discardStaged() = withContext(io) {
        stagingMutex.withLock {
            deleteStaged()
        }
    }

    suspend fun restoreChecked(): Unit = withContext(io) {
        stagingMutex.withLock {
            runExclusiveIngestion {
                runExclusiveHealthSync {
                    restoreLocked()
                }
            }
        }
    }

    @Suppress("ThrowsCount") // one distinct failure per restore step
    private suspend fun restoreLocked() {
        val staged = stagedFile()
        if (!staged.isFile) throw IOException("Choose the backup again.")
        val keep = storage.newBeforeRestoreCopy()
        try {
            storage.vacuumInto(keep)
        } catch (e: SQLException) {
            keep.delete()
            throw IOException("Your current data could not be kept as a copy, so nothing was changed.", e)
        }
        val target = storage.databaseFile
        target.parentFile?.mkdirs()
        val incoming = File(target.path + ".restoring")
        incoming.delete()
        try {
            storage.copyFile(staged, incoming)
        } catch (e: IOException) {
            incoming.delete()
            keep.delete()
            throw e
        }
        storage.pruneBeforeRestore()
        storage.closeDatabase()
        SIDE_FILES.forEach { File(target.path + it).delete() }
        if (!incoming.renameTo(target)) {
            storage.copyFile(incoming, target)
            incoming.delete()
        }
        deleteStaged()
        // Bookkeeping of this installation no longer matches the data: start over like after an Android restore.
        checkpoint.clear()
        resetHealthImport()
        changes.value++
    }

    private fun copyUriWithCap(uri: String, target: File) {
        val input = storage.openInputStream(uri) ?: throw IOException(UNREADABLE)
        input.use { stream ->
            target.outputStream().use { out ->
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                var total = 0L
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBackupBytes) throw BackupTooLargeException()
                    out.write(buffer, 0, read)
                }
            }
        }
    }

    private fun write(file: File, uri: String) {
        val out = storage.openOutputStream(uri) ?: throw IOException("The file can't be written.")
        out.use { stream -> file.inputStream().use { it.copyTo(stream) } }
    }

    private fun stagedFile(): File = File(storage.cacheDir, STAGED_NAME)

    private fun deleteStaged() {
        val staged = stagedFile()
        staged.delete()
        SIDE_FILES.forEach { File(staged.path + it).delete() }
    }

    @Suppress("ReturnCount", "TooGenericExceptionCaught") // untrusted files can throw SQLite/Runtime exceptions
    private fun inspect(file: File): BackupCheck {
        if (!hasSqliteMagicHeader(file)) return BackupCheck.Invalid(NOT_A_BACKUP)
        val readOnlyCheck = try {
            storage.openReadOnly(file).use { db -> inspectReadOnly(db, file.length()) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return BackupCheck.Invalid(NOT_A_BACKUP)
        }
        if (readOnlyCheck !is BackupCheck.Valid) return readOnlyCheck
        return try {
            storage.foldWal(file)
            BackupCheck.Valid(readOnlyCheck.summary.copy(sizeBytes = file.length()))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            BackupCheck.Invalid(NOT_A_BACKUP)
        }
    }

    private fun hasSqliteMagicHeader(file: File): Boolean {
        if (file.length() < SQLITE_MAGIC.size) return false
        val header = ByteArray(SQLITE_MAGIC.size)
        val read = file.inputStream().use { input ->
            var offset = 0
            while (offset < header.size) {
                val n = input.read(header, offset, header.size - offset)
                if (n < 0) break
                offset += n
            }
            offset
        }
        return read == SQLITE_MAGIC.size && header.contentEquals(SQLITE_MAGIC)
    }

    @Suppress("ReturnCount") // one check per reason an untrusted database cannot be restored
    private fun inspectReadOnly(db: ReadOnlyBackupDb, size: Long): BackupCheck {
        if (db.quickCheck() != "ok") return BackupCheck.Invalid("The file is damaged.")
        val version = db.version
        if (version > DatabaseFiles.CURRENT_VERSION) {
            return BackupCheck.Invalid("This backup is from a newer version of Taskmonium. Update the app first.")
        }
        if (version < 1) return BackupCheck.Invalid(NOT_A_BACKUP)
        if (db.triggerOrViewCount() > 0) return BackupCheck.Invalid(NOT_A_BACKUP)
        if (!hasRequiredSchema(db)) return BackupCheck.Invalid(NOT_A_BACKUP)
        return BackupCheck.Valid(
            BackupSummary(
                schemaVersion = version,
                sessionCount = db.queryLong("SELECT COUNT(*) FROM usage_sessions") ?: 0,
                goalCount = db.queryLong("SELECT COUNT(*) FROM usage_rules") ?: 0,
                firstDay = db.queryLong("SELECT MIN(day_epoch) FROM usage_sessions")?.let(LocalDate::ofEpochDay),
                lastDay = db.queryLong("SELECT MAX(day_epoch) FROM usage_sessions")?.let(LocalDate::ofEpochDay),
                sizeBytes = size,
            ),
        )
    }

    private fun hasRequiredSchema(db: ReadOnlyBackupDb): Boolean {
        val tables = db.tableNames()
        return REQUIRED_COLUMNS.all { (table, expected) ->
            table in tables && db.columnNames(table).containsAll(expected)
        }
    }

    private class BackupTooLargeException : IOException()

    companion object {
        const val MAX_BACKUP_BYTES = 512L * 1024 * 1024
        private const val COPY_BUFFER_BYTES = 64 * 1024
        private const val STAGED_NAME = "restore-staged.db"
        private const val NOT_A_BACKUP = "This file is not a Taskmonium backup."
        private const val UNREADABLE = "The file could not be read."
        private const val TOO_LARGE = "This file is too large to be a Taskmonium backup."
        private val SIDE_FILES = listOf("-wal", "-shm", "-journal")
        private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        val REQUIRED_COLUMNS: Map<String, Set<String>> = mapOf(
            "usage_sessions" to setOf("id", "package_name", "start_ms", "end_ms", "day_epoch"),
            "usage_rules" to setOf("id", "target_type", "type", "minutes_per_day", "active_days_mask", "enabled"),
            "apps" to setOf(
                "package_name",
                "label",
                "system_category",
                "is_installed",
                "excluded_by_default",
                "user_excluded",
                "category_id",
                "first_seen_ms",
            ),
        )
    }
}

@Suppress("TooManyFunctions") // one operation per backup file action
internal interface BackupStorage {
    val cacheDir: File
    val databaseFile: File
    fun listCopies(): List<DatabaseCopy>
    fun copyFile(name: String): File?
    fun newBeforeRestoreCopy(): File
    fun pruneBeforeRestore()
    fun databaseSizeBytes(): Long
    fun openInputStream(uri: String): InputStream?
    fun openOutputStream(uri: String): OutputStream?
    fun copyFile(source: File, target: File)
    fun vacuumInto(file: File)
    fun closeDatabase()
    fun foldWal(file: File)
    fun openReadOnly(file: File): ReadOnlyBackupDb
}

internal interface ReadOnlyBackupDb : Closeable {
    val version: Int
    fun quickCheck(): String?
    fun triggerOrViewCount(): Int
    fun tableNames(): Set<String>
    fun columnNames(table: String): Set<String>
    fun queryLong(sql: String): Long?
}

@Suppress("TooManyFunctions") // thin adapter wrapping Android/SQLite APIs for BackupStorage
private class AndroidBackupStorage(private val context: Context, private val database: DatabaseMaintenance) :
    BackupStorage {
    override val cacheDir: File get() = context.cacheDir

    override val databaseFile: File get() = DatabaseFiles.databaseFile(context)

    override fun listCopies(): List<DatabaseCopy> = DatabaseFiles.listCopies(context)

    override fun copyFile(name: String): File? = DatabaseFiles.copyFile(context, name)

    override fun newBeforeRestoreCopy(): File = DatabaseFiles.newCopyFile(context, DatabaseCopyKind.BEFORE_RESTORE)

    override fun pruneBeforeRestore() = DatabaseFiles.prune(context, "before-restore-")

    override fun databaseSizeBytes(): Long = DatabaseFiles.sizeBytes(context)

    override fun openInputStream(uri: String): InputStream? = context.contentResolver.openInputStream(Uri.parse(uri))

    override fun openOutputStream(uri: String): OutputStream? =
        context.contentResolver.openOutputStream(Uri.parse(uri), "wt")

    override fun copyFile(source: File, target: File) {
        source.copyTo(target, overwrite = true)
    }

    override fun vacuumInto(file: File) = database.vacuumInto(file)

    override fun closeDatabase() = database.close()

    override fun foldWal(file: File) = DatabaseFiles.foldWal(file)

    override fun openReadOnly(file: File): ReadOnlyBackupDb = AndroidReadOnlyBackupDb(
        SQLiteDatabase.openDatabase(
            file.path,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
        ),
    )
}

private class AndroidReadOnlyBackupDb(private val db: SQLiteDatabase) : ReadOnlyBackupDb {
    override val version: Int get() = db.version

    override fun quickCheck(): String? =
        db.rawQuery("PRAGMA quick_check", null).use { if (it.moveToFirst()) it.getString(0) else null }

    override fun triggerOrViewCount(): Int = db.rawQuery(
        "SELECT COUNT(*) FROM sqlite_master WHERE type IN ('trigger', 'view')",
        null,
    ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    override fun tableNames(): Set<String> = buildSet {
        db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { cursor ->
            while (cursor.moveToNext()) {
                cursor.getString(0)?.let(::add)
            }
        }
    }

    override fun columnNames(table: String): Set<String> {
        require(table in DatabaseBackupCoordinator.REQUIRED_COLUMNS)
        return buildSet {
            db.rawQuery("PRAGMA table_info(`$table`)", null).use { cursor ->
                val index = cursor.getColumnIndex("name")
                if (index >= 0) {
                    while (cursor.moveToNext()) {
                        cursor.getString(index)?.let(::add)
                    }
                }
            }
        }
    }

    override fun queryLong(sql: String): Long? = db.rawQuery(sql, null).use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
    }

    override fun close() = db.close()
}
