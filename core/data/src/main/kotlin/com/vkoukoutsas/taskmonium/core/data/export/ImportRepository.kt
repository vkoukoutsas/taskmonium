package com.vkoukoutsas.taskmonium.core.data.export

import android.content.Context
import android.database.SQLException
import android.net.Uri
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthConnectSync
import com.vkoukoutsas.taskmonium.core.data.ingest.UsageIngestor
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.database.dao.CategoryDao
import com.vkoukoutsas.taskmonium.core.database.dao.DeviceDao
import com.vkoukoutsas.taskmonium.core.database.dao.ImportDao
import com.vkoukoutsas.taskmonium.core.database.dao.PrivacyDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.model.ImportCounts
import com.vkoukoutsas.taskmonium.core.model.ImportException
import com.vkoukoutsas.taskmonium.core.model.ImportPreview
import com.vkoukoutsas.taskmonium.core.model.ImportSource
import com.vkoukoutsas.taskmonium.core.portability.ArchiveReader
import com.vkoukoutsas.taskmonium.core.portability.ExportArchive
import com.vkoukoutsas.taskmonium.core.portability.ExportFormatException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * DATA-08: "Import backup" of an export (docs/EXPORT_FORMAT.md). The file is read and checked completely and a
 * preview shown before anything is written; the import then runs in one transaction, never during an ingestion.
 * Importing the same file again adds nothing.
 */
interface ImportRepository {
    /** Reads and checks the export at [uri]; nothing is written. Throws [ImportException]. */
    suspend fun preview(uri: Uri): ImportPreview

    /**
     * Imports the file of the last [preview]. [source] is used only when the preview did not know whose export it is.
     * Returns what was written. Throws [ImportException].
     */
    suspend fun importPreviewed(source: ImportSource): ImportCounts

    /** Forgets the previewed file. */
    fun discard()
}

@Singleton
@Suppress("LongParameterList") // Hilt dependencies wired into ImportCoordinator
internal class ZipImportRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    importDao: ImportDao,
    deviceDao: DeviceDao,
    categoryDao: CategoryDao,
    appDao: AppDao,
    sessionDao: UsageSessionDao,
    privacyDao: PrivacyDao,
    ingestor: UsageIngestor,
    healthSync: HealthConnectSync,
    device: ExportDevice,
    time: TimeSource,
    @Dispatcher(AppDispatchers.IO) io: CoroutineDispatcher,
) : ImportRepository {

    private val coordinator = ImportCoordinator(
        importDao = importDao,
        deviceDao = deviceDao,
        categoryDao = categoryDao,
        appDao = appDao,
        sessionDao = sessionDao,
        privacyDao = privacyDao,
        ingestor = ingestor,
        healthSync = healthSync,
        currentDeviceId = device::id,
        deviceModel = { device.model },
        time = time,
        io = io,
    )

    override suspend fun preview(uri: Uri): ImportPreview =
        coordinator.preview { context.contentResolver.openInputStream(uri) }

    override suspend fun importPreviewed(source: ImportSource): ImportCounts = coordinator.importPreviewed(source)

    override fun discard() = coordinator.discard()
}

@Suppress("LongParameterList") // pure-JVM import coordinator for ZipImportRepository
internal class ImportCoordinator(
    private val importDao: ImportDao,
    private val deviceDao: DeviceDao,
    private val categoryDao: CategoryDao,
    private val appDao: AppDao,
    private val sessionDao: UsageSessionDao,
    private val privacyDao: PrivacyDao,
    private val ingestor: UsageIngestor,
    private val healthSync: HealthConnectSync,
    private val currentDeviceId: () -> String,
    private val deviceModel: () -> String,
    private val time: TimeSource,
    private val io: CoroutineDispatcher,
) {
    private val staged = AtomicReference<ExportArchive?>(null)

    suspend fun preview(open: () -> InputStream?): ImportPreview = withContext(io) {
        staged.set(null)
        val read = read(open)
        val archive = LocalPolicies(privacyDao.policies()).apply(read)
        val local = localState(archive)
        val asThisPhone = ImportPlanner(archive, local, ImportSource.THIS_PHONE)
        val known = asThisPhone.knownSource()
        val manifest = archive.manifest
        val model = deviceModel()
        staged.set(read)
        ImportPreview(
            sourceLabel = manifest.sourceDevice.label,
            exportedAtMillis = Instant.parse(manifest.exportedAt).toEpochMilli(),
            firstDay = manifest.range?.firstDay?.let(LocalDate::parse),
            lastDay = manifest.range?.lastDay?.let(LocalDate::parse),
            sessionsInFile = read.sessions.size,
            knownSource = known,
            suggestedSource = known ?: if (model.isNotEmpty() && manifest.sourceDevice.model == model) {
                ImportSource.THIS_PHONE
            } else {
                ImportSource.OTHER_PHONE
            },
            asThisPhone = asThisPhone.plan().counts,
            asOtherPhone = ImportPlanner(archive, local, ImportSource.OTHER_PHONE).plan().counts,
        )
    }

    suspend fun importPreviewed(source: ImportSource): ImportCounts = withContext(io) {
        val pending = staged.getAndSet(null) ?: throw ImportException("Choose the file again.")
        try {
            ingestor.exclusive {
                healthSync.exclusive {
                    // Planned again under the locks: data, health, or a tracking policy may have changed since preview.
                    val archive = LocalPolicies(privacyDao.policies()).apply(pending)
                    val local = localState(archive)
                    val planner = ImportPlanner(archive, local, source)
                    val fromThisPhone = planner.effectiveSource == ImportSource.THIS_PHONE
                    val plan = planner.plan()
                    val now = time.nowMillis()
                    val batch = plan.batch.copy(
                        retainedTotals = if (fromThisPhone) retainedTotals(archive) else emptyList(),
                    )
                        .withFitness(archive.fitness, fromThisPhone, now)
                        .withHealth(archive.health, fromThisPhone, now)
                    val outcome = importDao.apply(batch)
                    plan.counts.copy(
                        sessionsAdded = outcome.sessionsAdded,
                        sessionsRemoved = outcome.sessionsRemoved,
                        categoriesAdded = outcome.categoriesAdded,
                        appsAdded = outcome.appsAdded,
                        goalsAdded = outcome.rulesAdded,
                        entriesAdded = outcome.entriesAdded,
                    )
                }
            }
        } catch (e: SQLException) {
            throw ImportException("The import could not be saved, so nothing was changed.", e)
        }
    }

    /** DNT-09: kept daily totals, one row per app and day (several phones' totals of a day add up). */
    private fun retainedTotals(archive: ExportArchive): List<RetainedDailyTotalEntity> =
        archive.untrackedDaily.groupBy { it.packageName to it.day }.map { (key, rows) ->
            RetainedDailyTotalEntity(key.first, key.second.toEpochDay(), rows.sumOf { it.foregroundMs })
        }

    fun discard() {
        staged.set(null)
    }

    private fun read(open: () -> InputStream?): ExportArchive = try {
        val input = open() ?: throw IOException("unreadable")
        input.buffered(BUFFER).use { ArchiveReader().read(it) }
    } catch (e: ExportFormatException) {
        throw ImportException("This file can't be imported: ${e.message}.", e)
    } catch (e: IOException) {
        throw ImportException("The file could not be read.", e)
    } catch (e: SecurityException) {
        throw ImportException("The file could not be read.", e)
    }

    private suspend fun localState(archive: ExportArchive): LocalState {
        val currentId = currentDeviceId()
        val phones = canonicalDeviceMap(archive.manifest.devices).values.toSet() - currentId
        return LocalState(
            currentDeviceId = currentId,
            devices = deviceDao.all(),
            earliestLocalStartMs = sessionDao.earliestSessionStart(),
            categories = categoryDao.all(),
            apps = appDao.all(),
            ruleUids = importDao.ruleUids().toSet(),
            goalEntryUids = importDao.goalEntryUids().toSet(),
            storedKeys = phones.associateWith { id ->
                importDao.sessionKeysOf(id).mapTo(HashSet()) { SessionKey(it.packageName, it.startMs) }
            },
            nowMs = time.nowMillis(),
        )
    }

    private companion object {
        const val BUFFER = 64 * 1024
    }
}
