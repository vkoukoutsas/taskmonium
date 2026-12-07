package com.vkoukoutsas.taskmonium.core.data.export

import android.content.Context
import android.database.SQLException
import android.net.Uri
import android.provider.DocumentsContract
import com.vkoukoutsas.taskmonium.core.common.app.AppVersionProvider
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthConnectSync
import com.vkoukoutsas.taskmonium.core.data.ingest.UsageIngestor
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseFiles
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.ExportSummary
import com.vkoukoutsas.taskmonium.core.portability.AppInfo
import com.vkoukoutsas.taskmonium.core.portability.SourceDevice
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.format.DateTimeFormatter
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
@Suppress("LongParameterList") // Hilt dependencies wired into ExportCoordinator
internal class ZipExportRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    exporter: ArchiveExporter,
    device: ExportDevice,
    checkpoint: IngestionCheckpointDataSource,
    appVersion: AppVersionProvider,
    ingestor: UsageIngestor,
    healthSync: HealthConnectSync,
    time: TimeSource,
    @Dispatcher(AppDispatchers.IO) io: CoroutineDispatcher,
) : ExportRepository {

    private val coordinator = ExportCoordinator(
        packageName = context.packageName,
        exporter = exporter,
        deviceSource = device::source,
        deviceModel = { device.model },
        lastIngestedAtNow = checkpoint::lastIngestedAtNow,
        versionName = appVersion::versionName,
        ingestor = ingestor,
        healthSync = healthSync,
        time = time,
        io = io,
    )

    override fun suggestedFileName(): String = coordinator.suggestedFileName()

    override suspend fun exportTo(uri: Uri, onProgress: (Float) -> Unit): ExportSummary = coordinator.exportTo(
        open = { context.contentResolver.openOutputStream(uri, "wt") },
        discard = { discard(uri) },
        onProgress = onProgress,
    )

    private fun discard(uri: Uri) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
    }
}

@Suppress("LongParameterList") // pure-JVM export coordinator for ZipExportRepository
internal class ExportCoordinator(
    private val packageName: String,
    private val exporter: ArchiveExporter,
    private val deviceSource: () -> SourceDevice,
    private val deviceModel: () -> String,
    private val lastIngestedAtNow: suspend () -> Long?,
    private val versionName: () -> String,
    private val ingestor: UsageIngestor,
    private val healthSync: HealthConnectSync,
    private val time: TimeSource,
    private val io: CoroutineDispatcher,
) {
    fun suggestedFileName(): String {
        val stamp = STAMP.format(Instant.ofEpochMilli(time.nowMillis()).atZone(time.zone()))
        val label = deviceModel().replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').ifEmpty { "phone" }
        return "taskmonium-$label-$stamp.zip"
    }

    suspend fun exportTo(
        open: () -> OutputStream?,
        discard: () -> Unit,
        onProgress: (Float) -> Unit = {},
    ): ExportSummary = withContext(io) {
        try {
            ingestor.exclusive {
                healthSync.exclusive {
                    // Read before the data: coverage then never claims more than what the export holds.
                    val origin = ExportOrigin(
                        device = deviceSource(),
                        app = AppInfo(packageName, versionName(), DatabaseFiles.CURRENT_VERSION),
                        exportedAtMs = time.nowMillis(),
                        lastIngestedAtMs = lastIngestedAtNow(),
                    )
                    val stream = open() ?: throw IOException("The chosen file can't be written.")
                    stream.buffered(BUFFER).let(::CountingStream).use { out ->
                        val summary = exporter.export(out, origin) { done, total ->
                            onProgress(done.toFloat() / total)
                        }
                        out.flush()
                        summary.copy(bytes = out.count)
                    }
                }
            }
        } catch (e: CancellationException) {
            discard()
            throw e
        } catch (e: IOException) {
            discard()
            throw e
        } catch (e: SecurityException) {
            discard()
            throw IOException("The chosen location can't be written.", e)
        } catch (e: SQLException) {
            discard()
            throw IOException("Your data could not be read for the export.", e)
        } catch (e: IllegalArgumentException) {
            discard()
            throw IOException("The chosen file can't be written.", e)
        }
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
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    }
}
