package com.vkoukoutsas.taskmonium.core.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.log.AppLog
import com.vkoukoutsas.taskmonium.core.common.log.LogLevel
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.datastore.AutoBackupDataSource
import com.vkoukoutsas.taskmonium.core.model.AutoBackupOutcome
import com.vkoukoutsas.taskmonium.core.model.AutoBackupPolicy
import com.vkoukoutsas.taskmonium.core.model.ExportSummary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class AutoBackupRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    private val dataStoreScope = CoroutineScope(SupervisorJob())
    private val loggedWarnings = mutableListOf<Pair<String, Throwable?>>()

    private lateinit var store: AutoBackupDataSource
    private lateinit var clock: MutableTimeSource
    private lateinit var storage: FakeAutoBackupStorage

    @Before
    fun setUp() {
        AppLog.install { level, tag, _, error ->
            if (level >= LogLevel.WARN) loggedWarnings += tag to error
        }
        store = AutoBackupDataSource(
            PreferenceDataStoreFactory.create(scope = dataStoreScope) {
                tmp.newFile("auto_backup.preferences_pb")
            },
        )
        clock = MutableTimeSource(
            zone = ZoneId.of("Europe/Athens"),
            now = Instant.parse("2026-12-07T12:00:00Z").toEpochMilli(),
        )
        storage = FakeAutoBackupStorage(tmp.newFolder("cache"))
    }

    @After
    fun tearDown() {
        AppLog.install { _, _, _, _ -> }
        dataStoreScope.cancel()
    }

    private fun coordinator(dispatcher: CoroutineDispatcher): AutoBackupCoordinator =
        AutoBackupCoordinator(store = store, time = clock, io = dispatcher, storage = storage)

    @Test
    fun `setFolder takes new permission before releasing old folder permission`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.folderNames[TREE_A] = "Folder A"
        storage.folderNames[TREE_B] = "Folder B"

        assertThat(repo.setFolder(TREE_A)).isInstanceOf(AutoBackupOutcome.Saved::class.java)
        storage.events.clear()

        assertThat(repo.setFolder(TREE_B)).isInstanceOf(AutoBackupOutcome.Saved::class.java)

        val takeIndex = storage.events.indexOf("take:$TREE_B")
        val releaseIndex = storage.events.indexOf("release:$TREE_A")
        assertThat(takeIndex).isAtLeast(0)
        assertThat(releaseIndex).isGreaterThan(takeIndex)
        assertThat(store.current().folderUri).isEqualTo(TREE_B)
        assertThat(repo.status.first().folderName).isEqualTo("Folder B")
    }

    @Test
    fun `setFolder failure taking new permission keeps old folder and does not release it`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.folderNames[TREE_A] = "Folder A"
        assertThat(repo.setFolder(TREE_A)).isInstanceOf(AutoBackupOutcome.Saved::class.java)
        storage.events.clear()

        storage.takeAccessError = { uri ->
            if (uri == TREE_B) SecurityException("picker grant expired") else null
        }

        try {
            repo.setFolder(TREE_B)
            fail("Expected IOException when taking permission fails")
        } catch (expected: IOException) {
            assertThat(expected.cause).isInstanceOf(SecurityException::class.java)
        }

        assertThat(storage.events).doesNotContain("release:$TREE_A")
        assertThat(store.current().folderUri).isEqualTo(TREE_A)
        assertThat(repo.status.first().folderName).isEqualTo("Folder A")

        storage.takeAccessError = null
        assertThat(repo.run(force = true)).isInstanceOf(AutoBackupOutcome.Saved::class.java)
    }

    @Test
    fun `setFolder with same folder does not release its permission`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.folderNames[TREE_A] = "Folder A"
        repo.setFolder(TREE_A)
        storage.events.clear()

        repo.setFolder(TREE_A)

        assertThat(storage.events).contains("take:$TREE_A")
        assertThat(storage.events).doesNotContain("release:$TREE_A")
    }

    @Test
    fun `setFolder null clears DataStore before releasing permission and returns Off`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.folderNames[TREE_A] = "Folder A"
        repo.setFolder(TREE_A)
        var folderUriWhenReleased: String? = "unread"
        storage.onRelease = {
            folderUriWhenReleased = kotlinx.coroutines.runBlocking { store.current().folderUri }
        }

        val outcome = repo.setFolder(null)

        assertThat(outcome).isEqualTo(AutoBackupOutcome.Off)
        assertThat(folderUriWhenReleased).isNull()
        assertThat(store.current().folderUri).isNull()
    }

    @Test
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun `mutex serializes concurrent setFolder and run without racing on SAF`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = coordinator(dispatcher)
        storage.folderNames[TREE_A] = "Folder A"
        storage.folderNames[TREE_B] = "Folder B"
        repo.setFolder(TREE_A)
        storage.events.clear()
        clock.now += AutoBackupPolicy.INTERVAL.toMillis()

        val writeStarted = CompletableDeferred<Unit>()
        val writeGate = CompletableDeferred<Unit>()
        storage.onBeforeExport = { docUri ->
            if (docUri.startsWith("$TREE_A/")) {
                writeStarted.complete(Unit)
                writeGate.await()
            }
        }

        val workerJob = async { repo.run(force = false) }
        writeStarted.await()

        val uiJob = async { repo.setFolder(TREE_B) }
        runCurrent()

        assertThat(storage.events).doesNotContain("take:$TREE_B")
        assertThat(storage.events).doesNotContain("release:$TREE_A")
        assertThat(store.current().folderUri).isEqualTo(TREE_A)

        writeGate.complete(Unit)
        val workerOutcome = workerJob.await()
        val uiOutcome = uiJob.await()

        assertThat(workerOutcome).isInstanceOf(AutoBackupOutcome.Saved::class.java)
        assertThat(uiOutcome).isInstanceOf(AutoBackupOutcome.Saved::class.java)
        assertThat(storage.maxConcurrentWrites).isEqualTo(1)
        assertThat(store.current().folderUri).isEqualTo(TREE_B)
    }

    @Test
    fun `concurrent due run calls only write once`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = coordinator(dispatcher)
        storage.folderNames[TREE_A] = "Folder A"
        repo.setFolder(TREE_A)
        clock.now += AutoBackupPolicy.INTERVAL.toMillis()
        storage.events.clear()

        val firstGate = CompletableDeferred<Unit>()
        val firstStarted = CompletableDeferred<Unit>()
        storage.onBeforeExport = {
            if (!firstStarted.isCompleted) {
                firstStarted.complete(Unit)
                firstGate.await()
            }
        }

        val first = async { repo.run(force = false) }
        firstStarted.await()
        val second = async { repo.run(force = false) }
        firstGate.complete(Unit)

        assertThat(first.await()).isInstanceOf(AutoBackupOutcome.Saved::class.java)
        assertThat(second.await()).isEqualTo(AutoBackupOutcome.NotDue)
        assertThat(storage.events.count { it.startsWith("vacuum:") }).isEqualTo(1)
    }

    @Test
    fun `pruning delete failure does not mark completed backup as Failed`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.folderNames[TREE_A] = "Folder A"
        repo.setFolder(TREE_A)

        val folder = storage.folders.getValue(TREE_A)
        listOf(
            "2026-10-01",
            "2026-10-08",
            "2026-10-15",
            "2026-10-22",
            "2026-10-29",
        ).forEach { day ->
            folder["taskmonium-auto-$day.db"] = "$TREE_A/taskmonium-auto-$day.db"
            folder["taskmonium-auto-$day.zip"] = "$TREE_A/taskmonium-auto-$day.zip"
        }

        val attemptedDeletes = mutableListOf<String>()
        storage.deleteError = { docUri ->
            attemptedDeletes += docUri
            SecurityException("provider refused delete for $docUri")
        }

        val outcome = repo.run(force = true)

        assertThat(outcome).isInstanceOf(AutoBackupOutcome.Saved::class.java)
        assertThat(store.current().lastFailed).isFalse()
        assertThat(store.current().lastBackupAt).isEqualTo(clock.nowMillis())
        assertThat(attemptedDeletes).hasSize(4)
        assertThat(loggedWarnings).hasSize(4)
    }

    @Test
    fun `injected TimeSource controls local backup date and due schedule`() = runTest {
        val repo = coordinator(StandardTestDispatcher(testScheduler))
        storage.folderNames[TREE_A] = "Folder A"
        // 23:30 UTC on Dec 7 is 01:30 on Dec 8 in Europe/Athens (UTC+2).
        clock.now = Instant.parse("2026-12-07T23:30:00Z").toEpochMilli()

        val first = repo.setFolder(TREE_A) as AutoBackupOutcome.Saved
        assertThat(first.name).isEqualTo("taskmonium-auto-2026-12-08.db")
        assertThat(storage.folders.getValue(TREE_A).keys).containsExactly(
            "taskmonium-auto-2026-12-08.db",
            "taskmonium-auto-2026-12-08.zip",
        )

        clock.now += 3L * 24 * 60 * 60 * 1000
        assertThat(repo.run(force = false)).isEqualTo(AutoBackupOutcome.NotDue)

        clock.now += AutoBackupPolicy.INTERVAL.toMillis()
        val next = repo.run(force = false) as AutoBackupOutcome.Saved
        assertThat(next.name).isEqualTo("taskmonium-auto-2026-12-17.db")
    }

    private class MutableTimeSource(private val zone: ZoneId, var now: Long) : TimeSource {
        override fun nowMillis(): Long = now
        override fun zone(): ZoneId = zone
    }

    private class FakeAutoBackupStorage(override val cacheDir: File) : AutoBackupStorage {
        val events = mutableListOf<String>()
        val folderNames = mutableMapOf<String, String>()
        val folders = mutableMapOf<String, MutableMap<String, String>>()
        var takeAccessError: ((String) -> Throwable?)? = null
        var deleteError: ((String) -> Throwable?)? = null
        var onRelease: ((String) -> Unit)? = null
        var onBeforeExport: (suspend (String) -> Unit)? = null
        var activeWrites = 0
        var maxConcurrentWrites = 0

        override fun takeAccess(treeUri: String) {
            events += "take:$treeUri"
            takeAccessError?.invoke(treeUri)?.let { throw it }
            folders.getOrPut(treeUri) { mutableMapOf() }
        }

        override fun releaseAccess(treeUri: String) {
            events += "release:$treeUri"
            onRelease?.invoke(treeUri)
        }

        override fun folderName(treeUri: String): String? = folderNames[treeUri]

        override fun children(treeUri: String): Map<String, String> =
            folders[treeUri]?.toMap().orEmpty()

        override fun createDocument(treeUri: String, mime: String, name: String): String {
            val docUri = "$treeUri/$name"
            folders.getOrPut(treeUri) { mutableMapOf() }[name] = docUri
            return docUri
        }

        override fun writeFile(source: File, targetDocUri: String) {
            events += "write:$targetDocUri"
            check(source.isFile)
        }

        override fun vacuumInto(target: File) {
            events += "vacuum:${target.name}"
            activeWrites++
            maxConcurrentWrites = maxOf(maxConcurrentWrites, activeWrites)
            target.writeBytes(byteArrayOf(1, 2, 3, 4))
        }

        override suspend fun exportTo(targetDocUri: String): ExportSummary {
            events += "export:$targetDocUri"
            try {
                onBeforeExport?.invoke(targetDocUri)
                return ExportSummary(
                    sessionCount = 1,
                    categoryCount = 0,
                    ruleCount = 0,
                    entryCount = 0,
                    firstDay = LocalDate.of(2026, 12, 7),
                    lastDay = LocalDate.of(2026, 12, 7),
                    bytes = 100L,
                )
            } finally {
                activeWrites--
            }
        }

        override fun deleteDocument(docUri: String): Boolean {
            events += "delete:$docUri"
            deleteError?.invoke(docUri)?.let { throw it }
            folders.values.forEach { map -> map.entries.removeIf { it.value == docUri } }
            return true
        }
    }

    private companion object {
        const val TREE_A = "content://tree/a"
        const val TREE_B = "content://tree/b"
    }
}
