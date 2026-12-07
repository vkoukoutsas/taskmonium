package com.vkoukoutsas.taskmonium.core.data.repository

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.SQLException
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.common.log.AppLog
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.export.ExportRepository
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseMaintenance
import com.vkoukoutsas.taskmonium.core.datastore.AutoBackupDataSource
import com.vkoukoutsas.taskmonium.core.model.AutoBackupOutcome
import com.vkoukoutsas.taskmonium.core.model.AutoBackupPolicy
import com.vkoukoutsas.taskmonium.core.model.AutoBackupStatus
import com.vkoukoutsas.taskmonium.core.model.ExportSummary
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * D-2 / DATA-15: every week a backup like "Back up now" and an export like "Export backup" are written to a folder the
 * user chose (a cloud drive's folder, Downloads, a USB stick), and only the newest [AutoBackupPolicy.KEEP] automatic
 * copies of each are kept. The database copy restores this phone exactly; the export can be imported anywhere.
 * Nothing leaves the phone unless the chosen folder belongs to an app that syncs it; Taskmonium itself has no network.
 */
interface AutoBackupRepository {
    val status: Flow<AutoBackupStatus>

    /**
     * Uses the folder [tree] (from the system folder picker) from now on, keeping access to it across restarts, and
     * writes the first copy at once. Null turns automatic backup off and gives the folder access back.
     */
    suspend fun setFolder(tree: Uri?): AutoBackupOutcome

    /** The daily check: writes a copy when one is due ([force]: now). */
    suspend fun run(force: Boolean = false): AutoBackupOutcome
}

@Singleton
internal class SafAutoBackupRepository @Inject constructor(
    @ApplicationContext context: Context,
    database: DatabaseMaintenance,
    store: AutoBackupDataSource,
    exports: ExportRepository,
    time: TimeSource,
    @Dispatcher(AppDispatchers.IO) io: CoroutineDispatcher,
) : AutoBackupRepository {
    private val coordinator = AutoBackupCoordinator(
        store = store,
        time = time,
        io = io,
        storage = AndroidAutoBackupStorage(context, database, exports),
    )

    override val status: Flow<AutoBackupStatus> = coordinator.status

    override suspend fun setFolder(tree: Uri?): AutoBackupOutcome = coordinator.setFolder(tree?.toString())

    override suspend fun run(force: Boolean): AutoBackupOutcome = coordinator.run(force)
}

internal class AutoBackupCoordinator(
    private val store: AutoBackupDataSource,
    private val time: TimeSource,
    private val io: CoroutineDispatcher,
    private val storage: AutoBackupStorage,
) {
    private val mutex = Mutex()

    val status: Flow<AutoBackupStatus> = store.state.map {
        AutoBackupStatus(if (it.folderUri != null) it.folderName else null, it.lastBackupAt, it.lastFailed)
    }

    @Suppress("TooGenericExceptionCaught") // clean up taken permission on any failure saving to DataStore
    suspend fun setFolder(treeUri: String?): AutoBackupOutcome = withContext(io) {
        mutex.withLock {
            val oldUri = store.current().folderUri
            if (treeUri == null) {
                store.setFolder(null, null)
                oldUri?.let(storage::releaseAccess)
                return@withLock AutoBackupOutcome.Off
            }
            try {
                storage.takeAccess(treeUri)
            } catch (e: SecurityException) {
                throw IOException(FOLDER_FAILED, e)
            } catch (e: IllegalArgumentException) {
                throw IOException(FOLDER_FAILED, e)
            }
            val name = storage.folderName(treeUri)
            try {
                store.setFolder(treeUri, name)
            } catch (e: Throwable) {
                if (oldUri != treeUri) storage.releaseAccess(treeUri)
                throw e
            }
            if (oldUri != null && oldUri != treeUri) storage.releaseAccess(oldUri)
            runLocked(force = true)
        }
    }

    suspend fun run(force: Boolean = false): AutoBackupOutcome = withContext(io) {
        mutex.withLock { runLocked(force) }
    }

    private suspend fun runLocked(force: Boolean): AutoBackupOutcome {
        val state = store.current()
        val treeUri = state.folderUri
        val now = time.nowMillis()
        return when {
            treeUri == null -> AutoBackupOutcome.Off
            !force && !AutoBackupPolicy.isDue(state.lastBackupAt, now) -> AutoBackupOutcome.NotDue
            else -> executeBackup(treeUri, now)
        }
    }

    private suspend fun executeBackup(treeUri: String, now: Long): AutoBackupOutcome {
        val day = Instant.ofEpochMilli(now).atZone(time.zone()).toLocalDate()
        val outcome = try {
            write(treeUri, day)
        } catch (e: IOException) {
            AutoBackupOutcome.Failed(e.message ?: FAILED)
        } catch (e: SecurityException) {
            AutoBackupOutcome.Failed("Taskmonium can no longer write to the folder. Choose it again. (${e.message})")
        } catch (e: IllegalArgumentException) {
            AutoBackupOutcome.Failed("The folder is gone. Choose a folder again. (${e.message})")
        } catch (e: SQLException) {
            AutoBackupOutcome.Failed("The database could not be copied. (${e.message})")
        }
        if (outcome is AutoBackupOutcome.Saved) store.recordSuccess(now) else store.recordFailure()
        return outcome
    }

    private suspend fun write(treeUri: String, day: LocalDate): AutoBackupOutcome.Saved {
        val name = AutoBackupPolicy.fileName(day)
        val exportName = AutoBackupPolicy.exportFileName(day)
        val children = storage.children(treeUri)
        val temp = File(storage.cacheDir, "auto-backup-${System.nanoTime()}.db")
        try {
            storage.vacuumInto(temp)
            // A second run on the same day overwrites that day's copy instead of making "name (1).db".
            val target = children[name] ?: storage.createDocument(treeUri, MIME, name)
            storage.writeFile(temp, target)
            val exportTarget = children[exportName] ?: storage.createDocument(treeUri, ZIP_MIME, exportName)
            val exported = storage.exportTo(exportTarget)
            val totalBytes = temp.length() + exported.bytes
            AutoBackupPolicy.toDelete(children.keys + name + exportName).forEach { old ->
                children[old]?.let(::deleteOldBackup)
            }
            return AutoBackupOutcome.Saved(name, totalBytes)
        } finally {
            temp.delete()
        }
    }

    @Suppress("TooGenericExceptionCaught") // provider delete failures must not fail a completed backup
    private fun deleteOldBackup(docUri: String) {
        try {
            if (!storage.deleteDocument(docUri)) {
                AppLog.w(TAG, "Could not delete old automatic backup")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w(TAG, "Could not delete old automatic backup", e)
        }
    }

    private companion object {
        const val TAG = "AutoBackup"
        const val MIME = "application/vnd.sqlite3"
        const val ZIP_MIME = "application/zip"
        const val FAILED = "The backup could not be written to the folder."
        const val FOLDER_FAILED = "The folder could not be used."
    }
}

internal interface AutoBackupStorage {
    val cacheDir: File
    fun takeAccess(treeUri: String)
    fun releaseAccess(treeUri: String)
    fun folderName(treeUri: String): String?
    fun children(treeUri: String): Map<String, String>
    fun createDocument(treeUri: String, mime: String, name: String): String
    fun writeFile(source: File, targetDocUri: String)
    fun vacuumInto(target: File)
    suspend fun exportTo(targetDocUri: String): ExportSummary
    fun deleteDocument(docUri: String): Boolean
}

private class AndroidAutoBackupStorage(
    private val context: Context,
    private val database: DatabaseMaintenance,
    private val exports: ExportRepository,
) : AutoBackupStorage {
    private val resolver: ContentResolver get() = context.contentResolver

    override val cacheDir: File get() = context.cacheDir

    override fun takeAccess(treeUri: String) {
        resolver.takePersistableUriPermission(Uri.parse(treeUri), ACCESS)
    }

    override fun releaseAccess(treeUri: String) {
        val tree = Uri.parse(treeUri)
        val held = resolver.persistedUriPermissions.any { it.uri == tree }
        if (held) runCatching { resolver.releasePersistableUriPermission(tree, ACCESS) }
    }

    override fun folderName(treeUri: String): String? = runCatching {
        val tree = Uri.parse(treeUri)
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        resolver.query(folder, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    override fun children(treeUri: String): Map<String, String> {
        val tree = Uri.parse(treeUri)
        val listing = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
        val result = mutableMapOf<String, String>()
        resolver.query(listing, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                result[name] = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)).toString()
            }
        }
        return result
    }

    override fun createDocument(treeUri: String, mime: String, name: String): String {
        val tree = Uri.parse(treeUri)
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return DocumentsContract.createDocument(resolver, folder, mime, name)?.toString()
            ?: throw IOException(FAILED)
    }

    override fun writeFile(source: File, targetDocUri: String) {
        val out = resolver.openOutputStream(Uri.parse(targetDocUri), "wt") ?: throw IOException(FAILED)
        out.use { stream -> source.inputStream().use { it.copyTo(stream) } }
    }

    override fun vacuumInto(target: File) = database.vacuumInto(target)

    override suspend fun exportTo(targetDocUri: String): ExportSummary = exports.exportTo(Uri.parse(targetDocUri))

    override fun deleteDocument(docUri: String): Boolean =
        DocumentsContract.deleteDocument(resolver, Uri.parse(docUri))

    private companion object {
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        const val FAILED = "The backup could not be written to the folder."
    }
}
