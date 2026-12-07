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
import com.vkoukoutsas.taskmonium.core.data.export.ExportRepository
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseMaintenance
import com.vkoukoutsas.taskmonium.core.datastore.AutoBackupDataSource
import com.vkoukoutsas.taskmonium.core.model.AutoBackupOutcome
import com.vkoukoutsas.taskmonium.core.model.AutoBackupPolicy
import com.vkoukoutsas.taskmonium.core.model.AutoBackupStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Clock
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
    @ApplicationContext private val context: Context,
    private val database: DatabaseMaintenance,
    private val store: AutoBackupDataSource,
    private val exports: ExportRepository,
    @Dispatcher(AppDispatchers.IO) private val io: CoroutineDispatcher,
) : AutoBackupRepository {
    private val clock: Clock = Clock.systemDefaultZone()
    private val resolver: ContentResolver get() = context.contentResolver

    override val status: Flow<AutoBackupStatus> = store.state.map {
        AutoBackupStatus(if (it.folderUri != null) it.folderName else null, it.lastBackupAt, it.lastFailed)
    }

    override suspend fun setFolder(tree: Uri?): AutoBackupOutcome = withContext(io) {
        store.current().folderUri?.let { old -> releaseAccess(Uri.parse(old)) }
        if (tree == null) {
            store.setFolder(null, null)
            return@withContext AutoBackupOutcome.Off
        }
        resolver.takePersistableUriPermission(tree, ACCESS)
        store.setFolder(tree.toString(), folderName(tree))
        run(force = true)
    }

    override suspend fun run(force: Boolean): AutoBackupOutcome = withContext(io) {
        val state = store.current()
        val tree = state.folderUri?.let(Uri::parse) ?: return@withContext AutoBackupOutcome.Off
        val now = clock.millis()
        if (!force && !AutoBackupPolicy.isDue(state.lastBackupAt, now)) return@withContext AutoBackupOutcome.NotDue
        val outcome = try {
            write(tree, LocalDate.now(clock))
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
        outcome
    }

    private suspend fun write(tree: Uri, day: LocalDate): AutoBackupOutcome.Saved {
        val name = AutoBackupPolicy.fileName(day)
        val exportName = AutoBackupPolicy.exportFileName(day)
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val children = children(tree)
        val temp = File(context.cacheDir, "auto-backup-${System.nanoTime()}.db")
        try {
            database.vacuumInto(temp)
            // A second run on the same day overwrites that day's copy instead of making "name (1).db".
            val target = children[name] ?: create(folder, MIME, name)
            val out = resolver.openOutputStream(target, "wt") ?: throw IOException(FAILED)
            out.use { stream -> temp.inputStream().use { it.copyTo(stream) } }
            val exportTarget = children[exportName] ?: create(folder, ZIP_MIME, exportName)
            val exported = exports.exportTo(exportTarget)
            AutoBackupPolicy.toDelete(children.keys + name + exportName).forEach { old ->
                children[old]?.let { DocumentsContract.deleteDocument(resolver, it) }
            }
            return AutoBackupOutcome.Saved(name, temp.length() + exported.bytes)
        } finally {
            temp.delete()
        }
    }

    private fun create(folder: Uri, mime: String, name: String): Uri =
        DocumentsContract.createDocument(resolver, folder, mime, name) ?: throw IOException(FAILED)

    /** Display name → document URI of the files directly in the folder. */
    private fun children(tree: Uri): Map<String, Uri> {
        val listing = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
        val result = mutableMapOf<String, Uri>()
        resolver.query(listing, columns, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                result[name] = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
            }
        }
        return result
    }

    private fun folderName(tree: Uri): String? = runCatching {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        resolver.query(folder, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    private fun releaseAccess(tree: Uri) {
        val held = resolver.persistedUriPermissions.any { it.uri == tree }
        if (held) runCatching { resolver.releasePersistableUriPermission(tree, ACCESS) }
    }

    private companion object {
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        const val MIME = "application/vnd.sqlite3"
        const val ZIP_MIME = "application/zip"
        const val FAILED = "The backup could not be written to the folder."
    }
}
