package com.vkoukoutsas.taskmonium.core.data.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.vkoukoutsas.taskmonium.core.common.app.AppVersionProvider
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseFiles
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.CrashRecord
import com.vkoukoutsas.taskmonium.core.model.DiagnosticsReport
import com.vkoukoutsas.taskmonium.core.model.ProcessExit
import com.vkoukoutsas.taskmonium.core.model.WorkOutcome
import com.vkoukoutsas.taskmonium.core.model.WorkerStatus
import com.vkoukoutsas.taskmonium.core.usagestats.AppStandbyReader
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Properties
import javax.inject.Inject
import javax.inject.Singleton

/**
 * D-4 (RES-04 A): failures the owner can see without any network. Crashes are written by an uncaught-exception
 * handler, each background job records how its last run ended, and Android's own exit reasons (crashes, ANRs, kills)
 * are read when the report is built. Everything stays in `noBackupFilesDir/diagnostics` until the user shares it.
 *
 * Privacy: only exception class names and code lines are kept, never messages, because a message can contain an app
 * name, a goal name or a health value.
 */
interface DiagnosticsRepository {
    /** Installs the crash recorder. Called once from `Application.onCreate`. */
    fun install()

    /** Records how a run of the background job [name] ended. [error] is reduced to its class name. */
    suspend fun recordWork(name: String, outcome: WorkOutcome, error: Throwable? = null)

    suspend fun report(): DiagnosticsReport

    /** Forgets recorded crashes and job results (Android's exit reasons stay; they belong to the system). */
    suspend fun clear()
}

@Singleton
internal class LocalDiagnosticsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appVersion: AppVersionProvider,
    private val standby: AppStandbyReader,
    private val checkpoint: IngestionCheckpointDataSource,
    @Dispatcher(AppDispatchers.IO) private val io: CoroutineDispatcher,
) : DiagnosticsRepository {

    private val dir: File get() = File(context.noBackupFilesDir, "diagnostics").apply { mkdirs() }
    private val crashFile: File get() = File(dir, "crashes.txt")
    private val workerFile: File get() = File(dir, "workers.properties")
    private val lock = Any()

    override fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { appendCrash(thread.name, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    override suspend fun recordWork(name: String, outcome: WorkOutcome, error: Throwable?) = withContext(io) {
        synchronized(lock) {
            val props = loadWorkers()
            val now = System.currentTimeMillis().toString()
            props["$name.run"] = now
            props["$name.outcome"] = outcome.name
            when (outcome) {
                WorkOutcome.SUCCESS -> props["$name.success"] = now

                WorkOutcome.RETRY, WorkOutcome.FAILURE -> {
                    props["$name.failure"] = now
                    props["$name.error"] = error?.let(::className) ?: "no exception"
                }
            }
            workerFile.outputStream().use { props.store(it, null) }
        }
    }

    override suspend fun report(): DiagnosticsReport = withContext(io) {
        DiagnosticsReport(
            generatedAtMillis = System.currentTimeMillis(),
            appVersion = appVersion.versionName(),
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            databaseSizeBytes = DatabaseFiles.sizeBytes(context),
            standbyBucket = runCatching { standby.standbyBucket() }.getOrNull(),
            lastIngestedAtMillis = checkpoint.lastIngestedAtNow(),
            workers = readWorkers(),
            exits = readExits(),
            crashes = readCrashes(),
            copies = DatabaseFiles.listCopies(context),
        )
    }

    override suspend fun clear() = withContext(io) {
        synchronized(lock) {
            crashFile.delete()
            workerFile.delete()
        }
        Unit
    }

    private fun appendCrash(thread: String, error: Throwable) = synchronized(lock) {
        val entry = buildString {
            append(ENTRY).append(System.currentTimeMillis()).append(' ').append(thread).append('\n')
            append(safeTrace(error))
        }
        val kept = readCrashEntries().takeLast(MAX_CRASHES - 1) + entry
        crashFile.writeText(kept.joinToString("\n"))
    }

    private fun readCrashEntries(): List<String> = if (crashFile.isFile) {
        crashFile.readText().split(ENTRY).filter { it.isNotBlank() }.map { ENTRY + it.trimEnd() }
    } else {
        emptyList()
    }

    private fun readCrashes(): List<CrashRecord> = synchronized(lock) {
        readCrashEntries().mapNotNull { entry ->
            val header = entry.removePrefix(ENTRY).substringBefore('\n')
            val time = header.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
            CrashRecord(time, header.substringAfter(' '), entry.substringAfter('\n', ""))
        }.sortedByDescending { it.timeMillis }
    }

    private fun loadWorkers(): Properties = Properties().apply {
        if (workerFile.isFile) workerFile.inputStream().use { load(it) }
    }

    private fun readWorkers(): List<WorkerStatus> = synchronized(lock) {
        val props = loadWorkers()
        props.stringPropertyNames().map { it.substringBeforeLast('.') }.distinct().sorted().map { name ->
            WorkerStatus(
                name = name,
                lastRunMillis = props.getProperty("$name.run")?.toLongOrNull(),
                lastOutcome = props.getProperty("$name.outcome")?.let {
                    runCatching { WorkOutcome.valueOf(it) }.getOrNull()
                },
                lastSuccessMillis = props.getProperty("$name.success")?.toLongOrNull(),
                lastFailureMillis = props.getProperty("$name.failure")?.toLongOrNull(),
                lastError = props.getProperty("$name.error"),
            )
        }
    }

    private fun readExits(): List<ProcessExit> = runCatching {
        val manager = context.getSystemService(ActivityManager::class.java)
        manager.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS).map { info ->
            // REV-15: never keep ApplicationExitInfo.description, which can contain raw exception messages.
            ProcessExit(info.timestamp, exitReason(info.reason), description = null)
        }
    }.getOrDefault(emptyList())

    private companion object {
        const val ENTRY = "@@crash "
        const val MAX_CRASHES = 5
        const val MAX_EXITS = 10
    }
}

/** An exception's class name, with a cause chain of class names; no messages. */
internal fun className(error: Throwable): String = generateSequence(error) { it.cause.takeIf { cause -> cause !== it } }
    .take(MAX_CAUSES)
    .joinToString(" ← ") { it.javaClass.name }

/** Class names and code lines of [error] and its causes, without messages (they may hold user data). */
internal fun safeTrace(error: Throwable): String = buildString {
    generateSequence(error) { it.cause.takeIf { cause -> cause !== it } }.take(MAX_CAUSES).forEachIndexed { i, e ->
        if (i > 0) append("caused by ")
        append(e.javaClass.name).append('\n')
        e.stackTrace.take(MAX_FRAMES).forEach { append("  at ").append(it.toString()).append('\n') }
    }
}.trimEnd()

@Suppress("CyclomaticComplexMethod") // one name per ApplicationExitInfo reason
private fun exitReason(reason: Int): String = when (reason) {
    ApplicationExitInfo.REASON_CRASH -> "crash"
    ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
    ApplicationExitInfo.REASON_ANR -> "ANR (not responding)"
    ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive resource use"
    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "initialization failure"
    ApplicationExitInfo.REASON_SIGNALED -> "signaled"
    ApplicationExitInfo.REASON_EXIT_SELF -> "exited itself"
    ApplicationExitInfo.REASON_USER_REQUESTED -> "stopped by user"
    ApplicationExitInfo.REASON_USER_STOPPED -> "user stopped"
    ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency died"
    ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission change"
    ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "app updated"
    ApplicationExitInfo.REASON_FREEZER -> "freezer"
    ApplicationExitInfo.REASON_OTHER -> "other"
    else -> "unknown ($reason)"
}

private const val MAX_CAUSES = 4
private const val MAX_FRAMES = 25
