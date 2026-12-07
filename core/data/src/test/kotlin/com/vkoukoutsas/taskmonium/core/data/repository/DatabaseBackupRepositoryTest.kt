package com.vkoukoutsas.taskmonium.core.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseFiles
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.BackupCheck
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate

@Suppress("TooManyFunctions") // one test per validation, cleanup, and failure scenario
class DatabaseBackupRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    private val dataStoreScope = CoroutineScope(SupervisorJob())
    private lateinit var cacheDir: File
    private lateinit var dbFile: File
    private lateinit var copiesDir: File
    private lateinit var checkpoint: IngestionCheckpointDataSource
    private lateinit var storage: FakeBackupStorage
    private val ingestionMutex = Mutex()
    private val healthSyncMutex = Mutex()
    private var healthResetCount = 0

    @Before
    fun setUp() {
        cacheDir = tmp.newFolder("cache")
        val dbDir = tmp.newFolder("databases")
        dbFile = File(dbDir, DatabaseFiles.NAME).apply { writeText("live-db") }
        copiesDir = tmp.newFolder("db-copies")
        checkpoint = IngestionCheckpointDataSource(
            PreferenceDataStoreFactory.create(scope = dataStoreScope) {
                tmp.newFile("ingestion.preferences_pb")
            },
        )
        storage = FakeBackupStorage(cacheDir, dbFile, copiesDir)
        healthResetCount = 0
    }

    @After
    fun tearDown() {
        dataStoreScope.cancel()
    }

    private fun coordinator(
        dispatcher: CoroutineDispatcher,
        maxBackupBytes: Long = TEST_MAX_BYTES,
    ): DatabaseBackupCoordinator = DatabaseBackupCoordinator(
        storage = storage,
        checkpoint = checkpoint,
        resetHealthImport = { healthResetCount++ },
        runExclusiveIngestion = { block -> ingestionMutex.withLock { block() } },
        runExclusiveHealthSync = { block -> healthSyncMutex.withLock { block() } },
        io = dispatcher,
        maxBackupBytes = maxBackupBytes,
    )

    private fun stagedFile(): File = File(cacheDir, STAGED_NAME)

    private fun writeStaleStagedFiles() {
        val staged = stagedFile()
        staged.writeText("stale-staged")
        SIDE_FILES.forEach { File(staged.path + it).writeText("stale-sidecar") }
    }

    private fun assertNoStagedFilesExist() {
        val staged = stagedFile()
        assertThat(staged.exists()).isFalse()
        SIDE_FILES.forEach { assertThat(File(staged.path + it).exists()).isFalse() }
    }

    @Test
    fun `check deletes stale staged and sidecars before copying valid backup`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        writeStaleStagedFiles()
        storage.streams[BACKUP_URI] = sqliteHeaderBytes(BODY_BYTES)

        val result = repo.check(BACKUP_URI)

        assertThat(result).isInstanceOf(BackupCheck.Valid::class.java)
        val summary = (result as BackupCheck.Valid).summary
        assertThat(summary.schemaVersion).isEqualTo(DatabaseFiles.CURRENT_VERSION)
        assertThat(summary.sessionCount).isEqualTo(SESSIONS_COUNT)
        assertThat(summary.goalCount).isEqualTo(RULES_COUNT)
        assertThat(summary.firstDay).isEqualTo(LocalDate.ofEpochDay(FIRST_EPOCH_DAY))
        assertThat(summary.lastDay).isEqualTo(LocalDate.ofEpochDay(LAST_EPOCH_DAY))
        assertThat(stagedFile().isFile).isTrue()
        SIDE_FILES.forEach { assertThat(File(stagedFile().path + it).exists()).isFalse() }
        assertThat(storage.events).containsExactly("openReadOnly", "foldWal").inOrder()
    }

    @Test
    fun `check rejects oversized stream and deletes staged files without opening sqlite`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler), maxBackupBytes = SMALL_BYTE_CAP)
        writeStaleStagedFiles()
        storage.streams[BACKUP_URI] = sqliteHeaderBytes(SMALL_BYTE_CAP.toInt() + 1)

        val result = repo.check(BACKUP_URI)

        assertThat(result).isInstanceOf(BackupCheck.Invalid::class.java)
        assertNoStagedFilesExist()
        assertThat(storage.events).isEmpty()
    }

    @Test
    fun `check rejects non sqlite magic header without calling openReadOnly or foldWal`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        writeStaleStagedFiles()
        storage.streams[BACKUP_URI] = "PK\u0003\u0004not-a-sqlite-database".toByteArray()

        val result = repo.check(BACKUP_URI)

        assertThat(result).isInstanceOf(BackupCheck.Invalid::class.java)
        assertNoStagedFilesExist()
        assertThat(storage.events).isEmpty()
    }

    @Test
    fun `check rejects short file below magic header size without calling openReadOnly or foldWal`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.streams[BACKUP_URI] = SHORT_BYTES

        val result = repo.check(BACKUP_URI)

        assertThat(result).isInstanceOf(BackupCheck.Invalid::class.java)
        assertNoStagedFilesExist()
        assertThat(storage.events).isEmpty()
    }

    @Test
    fun `check rejects corrupt quick check without calling foldWal and deletes staged`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.streams[BACKUP_URI] = sqliteHeaderBytes(BODY_BYTES)
        storage.db.quickCheckResult = "*** in database main *** page 2 corrupt"

        val result = repo.check(BACKUP_URI)

        assertThat(result).isInstanceOf(BackupCheck.Invalid::class.java)
        assertNoStagedFilesExist()
        assertThat(storage.events).containsExactly("openReadOnly")
    }

    @Test
    fun `check cleans up staged when openReadOnly throws and never calls foldWal`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.streams[BACKUP_URI] = sqliteHeaderBytes(BODY_BYTES)
        storage.openReadOnlyError = IllegalStateException("corrupt header")

        val result = repo.check(BACKUP_URI)

        assertThat(result).isInstanceOf(BackupCheck.Invalid::class.java)
        assertNoStagedFilesExist()
        assertThat(storage.events).doesNotContain("foldWal")
    }

    @Test
    fun `check rejects schema version zero and newer version without calling foldWal`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.streams[BACKUP_URI] = sqliteHeaderBytes(BODY_BYTES)

        storage.db.version = 0
        assertThat(repo.check(BACKUP_URI)).isInstanceOf(BackupCheck.Invalid::class.java)
        assertNoStagedFilesExist()

        storage.db.version = DatabaseFiles.CURRENT_VERSION + 1
        val newer = repo.check(BACKUP_URI)
        assertThat(newer).isInstanceOf(BackupCheck.Invalid::class.java)
        assertThat((newer as BackupCheck.Invalid).reason).contains("newer version")
        assertNoStagedFilesExist()
        assertThat(storage.events).doesNotContain("foldWal")
    }

    @Test
    fun `check rejects database containing triggers or views without calling foldWal`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.streams[BACKUP_URI] = sqliteHeaderBytes(BODY_BYTES)
        storage.db.triggerOrViewCount = 1

        val result = repo.check(BACKUP_URI)

        assertThat(result).isInstanceOf(BackupCheck.Invalid::class.java)
        assertNoStagedFilesExist()
        assertThat(storage.events).containsExactly("openReadOnly")
    }

    @Test
    fun `check rejects missing required table or column without calling foldWal`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.streams[BACKUP_URI] = sqliteHeaderBytes(BODY_BYTES)

        storage.db.tables = setOf("usage_sessions", "usage_rules")
        assertThat(repo.check(BACKUP_URI)).isInstanceOf(BackupCheck.Invalid::class.java)
        assertNoStagedFilesExist()

        storage.db.tables = DatabaseBackupCoordinator.REQUIRED_COLUMNS.keys
        storage.db.columns["usage_sessions"] = setOf("id", "package_name", "start_ms", "end_ms")
        assertThat(repo.check(BACKUP_URI)).isInstanceOf(BackupCheck.Invalid::class.java)
        assertNoStagedFilesExist()
        assertThat(storage.events).doesNotContain("foldWal")
    }

    @Test
    fun `check deletes staged if foldWal fails after read-only inspection`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.streams[BACKUP_URI] = sqliteHeaderBytes(BODY_BYTES)
        storage.foldWalError = IOException("disk full during fold")

        val result = repo.check(BACKUP_URI)

        assertThat(result).isInstanceOf(BackupCheck.Invalid::class.java)
        assertNoStagedFilesExist()
        assertThat(storage.events).containsExactly("openReadOnly", "foldWal").inOrder()
    }

    @Test
    fun `discardStaged removes staged file and sidecars`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.streams[BACKUP_URI] = sqliteHeaderBytes(BODY_BYTES)
        assertThat(repo.check(BACKUP_URI)).isInstanceOf(BackupCheck.Valid::class.java)
        SIDE_FILES.forEach { File(stagedFile().path + it).writeText("sidecar") }

        repo.discardStaged()

        assertNoStagedFilesExist()
        try {
            repo.restoreChecked()
            fail("Expected IOException when staged file was discarded")
        } catch (expected: IOException) {
            assertThat(expected.message).isEqualTo("Choose the backup again.")
        }
    }

    @Test
    fun `restoreChecked copies staged to incoming before closeDatabase so DB survives copy failure`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.streams[BACKUP_URI] = sqliteHeaderBytes(BODY_BYTES)
        assertThat(repo.check(BACKUP_URI)).isInstanceOf(BackupCheck.Valid::class.java)
        checkpoint.setLastIngestedAt(LAST_INGESTED_MS)
        storage.copyError = { target ->
            if (target.name.endsWith(".restoring")) IOException("ENOSPC") else null
        }

        try {
            repo.restoreChecked()
            fail("Expected IOException on ENOSPC copy failure")
        } catch (expected: IOException) {
            assertThat(expected.message).isEqualTo("ENOSPC")
        }

        assertThat(storage.databaseClosed).isFalse()
        assertThat(dbFile.readText()).isEqualTo("live-db")
        assertThat(File(dbFile.path + ".restoring").exists()).isFalse()
        assertThat(checkpoint.lastIngestedAtNow()).isEqualTo(LAST_INGESTED_MS)
        assertThat(healthResetCount).isEqualTo(0)

        // Database remains open and usable for backups after the failed restore.
        val out = File(cacheDir, "post-failure-vacuum.db")
        storage.vacuumInto(out)
        assertThat(out.isFile).isTrue()
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `restoreChecked serializes with ingestion and HC locks, copies before close, and resets state`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        val stagedBytes = sqliteHeaderBytes(BODY_BYTES)
        storage.streams[BACKUP_URI] = stagedBytes
        assertThat(repo.check(BACKUP_URI)).isInstanceOf(BackupCheck.Valid::class.java)
        SIDE_FILES.forEach { File(dbFile.path + it).writeText("old-sidecar") }
        checkpoint.setLastIngestedAt(LAST_INGESTED_MS)
        storage.events.clear()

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

        val restoreJob = async { repo.restoreChecked() }
        runCurrent()
        assertThat(storage.events).isEmpty()
        assertThat(storage.databaseClosed).isFalse()

        releaseIngestion.complete(Unit)
        ingestionJob.await()
        runCurrent()
        assertThat(storage.events).isEmpty()
        assertThat(storage.databaseClosed).isFalse()

        releaseHc.complete(Unit)
        hcJob.await()
        restoreJob.await()

        assertThat(storage.events).containsExactly(
            "vacuumInto",
            "copy:${dbFile.name}.restoring",
            "pruneBeforeRestore",
            "closeDatabase",
        ).inOrder()
        assertThat(storage.databaseClosed).isTrue()
        assertThat(dbFile.readBytes()).isEqualTo(stagedBytes)
        SIDE_FILES.forEach { assertThat(File(dbFile.path + it).exists()).isFalse() }
        assertNoStagedFilesExist()
        assertThat(checkpoint.lastIngestedAtNow()).isNull()
        assertThat(healthResetCount).isEqualTo(1)
    }

    private fun sqliteHeaderBytes(totalBytes: Int): ByteArray {
        val result = ByteArray(totalBytes)
        SQLITE_MAGIC.copyInto(result)
        return result
    }

    @Suppress("TooManyFunctions") // fake BackupStorage implementation for JVM tests
    private class FakeBackupStorage(
        override val cacheDir: File,
        override val databaseFile: File,
        private val copiesDir: File,
    ) : BackupStorage {
        val events = mutableListOf<String>()
        val streams = mutableMapOf<String, ByteArray>()
        val db = FakeReadOnlyBackupDb()
        var openReadOnlyError: Throwable? = null
        var foldWalError: Throwable? = null
        var copyError: ((File) -> Throwable?)? = null
        var databaseClosed = false
        private var copyCounter = 0

        override fun listCopies(): List<DatabaseCopy> = emptyList()

        override fun copyFile(name: String): File? = File(copiesDir, name).takeIf { it.isFile }

        override fun newBeforeRestoreCopy(): File = File(copiesDir, "before-restore-${++copyCounter}.db")

        override fun pruneBeforeRestore() {
            events += "pruneBeforeRestore"
        }

        override fun databaseSizeBytes(): Long = databaseFile.length()

        override fun openInputStream(uri: String): InputStream? =
            streams[uri]?.let(::ByteArrayInputStream)

        override fun openOutputStream(uri: String): OutputStream = ByteArrayOutputStream()

        override fun copyFile(source: File, target: File) {
            events += "copy:${target.name}"
            copyError?.invoke(target)?.let { throw it }
            source.copyTo(target, overwrite = true)
        }

        override fun vacuumInto(file: File) {
            check(!databaseClosed) { "Database is already closed" }
            events += "vacuumInto"
            file.writeText("vacuumed")
        }

        override fun closeDatabase() {
            events += "closeDatabase"
            databaseClosed = true
        }

        override fun foldWal(file: File) {
            events += "foldWal"
            foldWalError?.let { throw it }
        }

        override fun openReadOnly(file: File): ReadOnlyBackupDb {
            events += "openReadOnly"
            openReadOnlyError?.let { throw it }
            return db
        }
    }

    private class FakeReadOnlyBackupDb : ReadOnlyBackupDb {
        override var version: Int = DatabaseFiles.CURRENT_VERSION
        var quickCheckResult: String? = "ok"
        var triggerOrViewCount: Int = 0
        var tables: Set<String> = DatabaseBackupCoordinator.REQUIRED_COLUMNS.keys
        val columns: MutableMap<String, Set<String>> = DatabaseBackupCoordinator.REQUIRED_COLUMNS
            .mapValues { it.value.toSet() }
            .toMutableMap()

        override fun quickCheck(): String? = quickCheckResult

        override fun triggerOrViewCount(): Int = triggerOrViewCount

        override fun tableNames(): Set<String> = tables

        override fun columnNames(table: String): Set<String> = columns[table].orEmpty()

        override fun queryLong(sql: String): Long? = when {
            "FROM usage_sessions" in sql && "COUNT(*)" in sql -> SESSIONS_COUNT
            "FROM usage_rules" in sql && "COUNT(*)" in sql -> RULES_COUNT
            "MIN(day_epoch)" in sql -> FIRST_EPOCH_DAY
            "MAX(day_epoch)" in sql -> LAST_EPOCH_DAY
            else -> null
        }

        override fun close() = Unit
    }

    private companion object {
        const val BACKUP_URI = "content://backups/taskmonium.db"
        const val STAGED_NAME = "restore-staged.db"
        const val TEST_MAX_BYTES = 1024L * 1024L
        const val SMALL_BYTE_CAP = 64L
        const val BODY_BYTES = 128
        const val SESSIONS_COUNT = 42L
        const val RULES_COUNT = 3L
        const val FIRST_EPOCH_DAY = 20_000L
        const val LAST_EPOCH_DAY = 20_010L
        const val LAST_INGESTED_MS = 1_700_000_000_000L
        val SIDE_FILES = listOf("-wal", "-shm", "-journal")
        val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        val SHORT_BYTES = byteArrayOf(1, 2, 3)
    }
}
