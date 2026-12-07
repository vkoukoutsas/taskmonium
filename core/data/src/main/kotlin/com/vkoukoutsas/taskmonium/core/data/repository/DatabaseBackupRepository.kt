package com.vkoukoutsas.taskmonium.core.data.repository

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseFiles
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseMaintenance
import com.vkoukoutsas.taskmonium.core.datastore.HealthSyncDataSource
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.BackupCheck
import com.vkoukoutsas.taskmonium.core.model.BackupSummary
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopy
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopyKind
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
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

    /**
     * Replaces the database with the last file that passed [check]. The current data is kept as a copy first; if that
     * fails nothing changes and [IOException] is thrown. After this the database is closed: restart the app.
     */
    suspend fun restoreChecked()
}

@Singleton
internal class LocalDatabaseBackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: DatabaseMaintenance,
    private val checkpoint: IngestionCheckpointDataSource,
    private val healthSync: HealthSyncDataSource,
    @Dispatcher(AppDispatchers.IO) private val io: CoroutineDispatcher,
) : DatabaseBackupRepository {

    private val changes = MutableStateFlow(0)

    override val copies: Flow<List<DatabaseCopy>> =
        changes.map { DatabaseFiles.listCopies(context) }.flowOn(io)

    override fun databaseSizeBytes(): Long = DatabaseFiles.sizeBytes(context)

    override suspend fun backUpTo(uri: Uri): Long = withContext(io) {
        val temp = File(context.cacheDir, "backup-${System.nanoTime()}.db")
        try {
            vacuumInto(temp)
            write(temp, uri)
            temp.length()
        } finally {
            temp.delete()
        }
    }

    override suspend fun saveCopyTo(name: String, uri: Uri) = withContext(io) {
        val file = DatabaseFiles.copyFile(context, name) ?: throw IOException("That copy no longer exists.")
        write(file, uri)
    }

    override suspend fun check(uri: Uri): BackupCheck = withContext(io) {
        val staged = stagedFile()
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                staged.outputStream().use { input.copyTo(it) }
            } ?: throw IOException("unreadable")
        }.fold(onSuccess = { inspect(staged) }, onFailure = { BackupCheck.Invalid("The file could not be read.") })
    }

    override suspend fun checkCopy(name: String): BackupCheck = withContext(io) {
        val file = DatabaseFiles.copyFile(context, name)
            ?: return@withContext BackupCheck.Invalid("That copy no longer exists.")
        val staged = stagedFile()
        file.copyTo(staged, overwrite = true)
        val wal = File(file.path + "-wal")
        if (wal.isFile) wal.copyTo(File(staged.path + "-wal"), overwrite = true)
        inspect(staged)
    }

    override suspend fun restoreChecked(): Unit = withContext(io) {
        val staged = stagedFile()
        if (!staged.isFile) throw IOException("Choose the backup again.")
        val keep = DatabaseFiles.newCopyFile(context, DatabaseCopyKind.BEFORE_RESTORE)
        try {
            vacuumInto(keep)
        } catch (e: android.database.SQLException) {
            keep.delete()
            throw IOException("Your current data could not be kept as a copy, so nothing was changed.", e)
        }
        DatabaseFiles.prune(context, "before-restore-")
        database.close()
        val target = DatabaseFiles.databaseFile(context)
        val incoming = File(target.path + ".restoring")
        staged.copyTo(incoming, overwrite = true)
        listOf("-wal", "-shm", "-journal").forEach { File(target.path + it).delete() }
        if (!incoming.renameTo(target)) {
            incoming.copyTo(target, overwrite = true)
            incoming.delete()
        }
        staged.delete()
        // Bookkeeping of this installation no longer matches the data: start over like after an Android restore.
        checkpoint.clear()
        healthSync.resetImport()
        changes.value++
    }

    private fun vacuumInto(file: File) {
        database.vacuumInto(file)
        changes.value++
    }

    private fun write(file: File, uri: Uri) {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("The file can't be written.")
        out.use { stream -> file.inputStream().use { it.copyTo(stream) } }
    }

    private fun stagedFile(): File = File(context.cacheDir, "restore-staged.db")

    @Suppress("ReturnCount")
    private fun inspect(file: File): BackupCheck {
        runCatching { DatabaseFiles.foldWal(file) }
            .onFailure { return BackupCheck.Invalid(NOT_A_BACKUP) }
        return runCatching {
            SQLiteDatabase.openDatabase(
                file.path,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
            ).use { db -> inspect(db, file.length()) }
        }.getOrElse { BackupCheck.Invalid(NOT_A_BACKUP) }
    }

    @Suppress("ReturnCount", "CyclomaticComplexMethod") // one check per reason a file can't be restored
    private fun inspect(db: SQLiteDatabase, size: Long): BackupCheck {
        val check = db.rawQuery("PRAGMA quick_check", null).use { if (it.moveToFirst()) it.getString(0) else null }
        if (check != "ok") return BackupCheck.Invalid("The file is damaged.")
        val version = db.version
        if (version > DatabaseFiles.CURRENT_VERSION) {
            return BackupCheck.Invalid("This backup is from a newer version of Taskmonium. Update the app first.")
        }
        val tables = db.rawQuery(
            "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' " +
                "AND name IN ('usage_sessions', 'usage_rules', 'apps')",
            null,
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        if (version < 1 || tables != REQUIRED_TABLES) return BackupCheck.Invalid(NOT_A_BACKUP)
        fun long(sql: String): Long? = db.rawQuery(sql, null).use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
        }
        return BackupCheck.Valid(
            BackupSummary(
                schemaVersion = version,
                sessionCount = long("SELECT COUNT(*) FROM usage_sessions") ?: 0,
                goalCount = long("SELECT COUNT(*) FROM usage_rules") ?: 0,
                firstDay = long("SELECT MIN(day_epoch) FROM usage_sessions")?.let(LocalDate::ofEpochDay),
                lastDay = long("SELECT MAX(day_epoch) FROM usage_sessions")?.let(LocalDate::ofEpochDay),
                sizeBytes = size,
            ),
        )
    }

    private companion object {
        const val NOT_A_BACKUP = "This file is not a Taskmonium backup."
        const val REQUIRED_TABLES = 3
    }
}
