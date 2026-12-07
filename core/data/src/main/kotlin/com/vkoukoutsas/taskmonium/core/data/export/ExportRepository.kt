package com.vkoukoutsas.taskmonium.core.data.export

import android.content.Context
import android.database.SQLException
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import com.vkoukoutsas.taskmonium.core.common.app.AppVersionProvider
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseFiles
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.ExportSummary
import com.vkoukoutsas.taskmonium.core.portability.AppInfo
import com.vkoukoutsas.taskmonium.core.portability.SourceDevice
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * DATA-01: "Export backup" in the open format (docs/EXPORT_FORMAT.md v1), a zip any spreadsheet, script or a later
 * Taskmonium can read. Unlike the database backup (D-2) it is not tied to this app's database version.
 */
interface ExportRepository {
    /** `taskmonium-<device>-<yyyyMMdd-HHmmss>.zip`, the name offered in the "Save as" picker. */
    fun suggestedFileName(): String

    /**
     * Writes the archive to [uri] (from the system file picker). [onProgress] gets a fraction 0..1. On failure the
     * partial file is removed where the provider allows, and [IOException] is thrown.
     */
    suspend fun exportTo(uri: Uri, onProgress: (Float) -> Unit = {}): ExportSummary
}

@Singleton
internal class ZipExportRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val exporter: ArchiveExporter,
    private val checkpoint: IngestionCheckpointDataSource,
    private val appVersion: AppVersionProvider,
    private val time: TimeSource,
    @Dispatcher(AppDispatchers.IO) private val io: CoroutineDispatcher,
) : ExportRepository {

    override fun suggestedFileName(): String {
        val stamp = STAMP.format(Instant.ofEpochMilli(time.nowMillis()).atZone(time.zone()))
        val label = Build.MODEL.orEmpty().replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').ifEmpty { "phone" }
        return "taskmonium-$label-$stamp.zip"
    }

    override suspend fun exportTo(uri: Uri, onProgress: (Float) -> Unit): ExportSummary = withContext(io) {
        // Read before the data: coverage then never claims more than what the export holds.
        val origin = ExportOrigin(
            device = SourceDevice(
                id = deviceId(),
                label = Build.MODEL.orEmpty().ifEmpty { "Android phone" },
                model = Build.MODEL.orEmpty(),
                sdkInt = Build.VERSION.SDK_INT,
                timeZone = time.zone().id,
            ),
            app = AppInfo(context.packageName, appVersion.versionName(), DatabaseFiles.CURRENT_VERSION),
            exportedAtMs = time.nowMillis(),
            lastIngestedAtMs = checkpoint.lastIngestedAtNow(),
        )
        try {
            val stream = context.contentResolver.openOutputStream(uri, "wt")
                ?: throw IOException("The chosen file can't be written.")
            stream.buffered(BUFFER).let(::CountingStream).use { out ->
                val summary = exporter.export(out, origin) { done, total -> onProgress(done.toFloat() / total) }
                out.flush()
                summary.copy(bytes = out.count)
            }
        } catch (e: IOException) {
            discard(uri)
            throw e
        } catch (e: SecurityException) {
            discard(uri)
            throw IOException("The chosen location can't be written.", e)
        } catch (e: SQLException) {
            discard(uri)
            throw IOException("Your data could not be read for the export.", e)
        }
    }

    /**
     * A random id for this installation, so exports of several phones merge without collisions (EXPORT_FORMAT §1).
     * Kept in `noBackupFilesDir`: a phone restored from Android backup is a new device with its own id.
     */
    private fun deviceId(): String {
        val file = File(context.noBackupFilesDir, DEVICE_ID_FILE)
        file.takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val id = UUID.randomUUID().toString()
        file.writeText(id)
        return id
    }

    private fun discard(uri: Uri) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
    }

    private class CountingStream(out: OutputStream) : FilterOutputStream(out) {
        var count = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            count += len
        }
    }

    private companion object {
        const val BUFFER = 64 * 1024
        const val DEVICE_ID_FILE = "export-device-id"
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    }
}
