package com.vkoukoutsas.taskmonium.core.data.export

import android.content.Context
import android.database.SQLException
import android.net.Uri
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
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
import java.time.Instant
import java.time.LocalDate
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
internal class ZipImportRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val importDao: ImportDao,
    private val deviceDao: DeviceDao,
    private val categoryDao: CategoryDao,
    private val appDao: AppDao,
    private val sessionDao: UsageSessionDao,
    private val privacyDao: PrivacyDao,
    private val ingestor: UsageIngestor,
    private val device: ExportDevice,
    private val time: TimeSource,
    @Dispatcher(AppDispatchers.IO) private val io: CoroutineDispatcher,
) : ImportRepository {

    @Volatile
    private var staged: ExportArchive? = null

    override suspend fun preview(uri: Uri): ImportPreview = withContext(io) {
        staged = null
        val read = read(uri)
        val archive = LocalPolicies(privacyDao.policies()).apply(read)
        val local = localState(archive)
        val asThisPhone = ImportPlanner(archive, local, ImportSource.THIS_PHONE)
        val known = asThisPhone.knownSource()
        val manifest = archive.manifest
        staged = read
        ImportPreview(
            sourceLabel = manifest.sourceDevice.label,
            exportedAtMillis = Instant.parse(manifest.exportedAt).toEpochMilli(),
            firstDay = manifest.range?.firstDay?.let(LocalDate::parse),
            lastDay = manifest.range?.lastDay?.let(LocalDate::parse),
            sessionsInFile = read.sessions.size,
            knownSource = known,
            suggestedSource = known ?: if (device.model.isNotEmpty() && manifest.sourceDevice.model == device.model) {
                ImportSource.THIS_PHONE
            } else {
                ImportSource.OTHER_PHONE
            },
            asThisPhone = asThisPhone.plan().counts,
            asOtherPhone = ImportPlanner(archive, local, ImportSource.OTHER_PHONE).plan().counts,
        )
    }

    override suspend fun importPreviewed(source: ImportSource): ImportCounts = withContext(io) {
        val pending = staged ?: throw ImportException("Choose the file again.")
        try {
            ingestor.exclusive {
                // Planned again under the lock: the data or a tracking policy may have changed since the preview.
                val archive = LocalPolicies(privacyDao.policies()).apply(pending)
                val local = localState(archive)
                val plan = ImportPlanner(archive, local, source).plan()
                val batch = plan.batch.copy(retainedTotals = retainedTotals(archive))
                    .withFitness(archive.fitness, source == ImportSource.THIS_PHONE, time.nowMillis())
                    .withHealth(archive.health, source == ImportSource.THIS_PHONE, time.nowMillis())
                val outcome = importDao.apply(batch)
                staged = null
                plan.counts.copy(
                    sessionsAdded = outcome.sessionsAdded,
                    sessionsRemoved = outcome.sessionsRemoved,
                    categoriesAdded = outcome.categoriesAdded,
                    appsAdded = outcome.appsAdded,
                    goalsAdded = outcome.rulesAdded,
                    entriesAdded = outcome.entriesAdded,
                )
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

    override fun discard() {
        staged = null
    }

    private fun read(uri: Uri): ExportArchive = try {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("unreadable")
        input.buffered(BUFFER).use { ArchiveReader().read(it) }
    } catch (e: ExportFormatException) {
        throw ImportException("This file can't be imported: ${e.message}.", e)
    } catch (e: IOException) {
        throw ImportException("The file could not be read.", e)
    } catch (e: SecurityException) {
        throw ImportException("The file could not be read.", e)
    }

    private suspend fun localState(archive: ExportArchive): LocalState {
        val currentId = device.id()
        val phones = archive.manifest.devices.map { it.aliasOf ?: it.id }.toSet() - currentId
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
