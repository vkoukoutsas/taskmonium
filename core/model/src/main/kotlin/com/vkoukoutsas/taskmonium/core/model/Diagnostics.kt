package com.vkoukoutsas.taskmonium.core.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** How a background job's last run ended (D-4 / RES-04). */
enum class WorkOutcome { SUCCESS, RETRY, FAILURE }

/** The last runs of one background job. [lastError] is an exception class name, never a message. */
data class WorkerStatus(
    val name: String,
    val lastRunMillis: Long? = null,
    val lastOutcome: WorkOutcome? = null,
    val lastSuccessMillis: Long? = null,
    val lastFailureMillis: Long? = null,
    val lastError: String? = null,
)

/**
 * Why Android ended the app's process (`ApplicationExitInfo`), for crashes, ANRs and kills.
 * [description] is retained only for compatibility and is never shared (REV-15).
 */
data class ProcessExit(val timeMillis: Long, val reason: String, val description: String? = null)

/** A crash recorded by the app itself. [trace] has class names and code lines only, no messages or user data. */
data class CrashRecord(val timeMillis: Long, val thread: String, val trace: String)

/**
 * D-4: everything the on-device diagnostics screen shows and "Share report" sends. It never contains usage, goal or
 * health values, app names the user tracks, or exception messages.
 */
data class DiagnosticsReport(
    val generatedAtMillis: Long,
    val appVersion: String,
    val androidRelease: String,
    val sdkInt: Int,
    val device: String,
    val databaseSizeBytes: Long,
    val standbyBucket: String?,
    val lastIngestedAtMillis: Long?,
    val workers: List<WorkerStatus>,
    val exits: List<ProcessExit>,
    val crashes: List<CrashRecord>,
    val copies: List<DatabaseCopy>,
)

/** Plain text for the share sheet. */
@Suppress("CyclomaticComplexMethod") // one optional line per report field
fun DiagnosticsReport.toShareText(zone: ZoneId = ZoneId.systemDefault()): String = buildString {
    fun time(millis: Long?) = millis?.let { REPORT_TIME.format(Instant.ofEpochMilli(it).atZone(zone)) } ?: "never"
    appendLine("Taskmonium diagnostics, ${time(generatedAtMillis)}")
    appendLine("App $appVersion · Android $androidRelease (API $sdkInt) · $device")
    appendLine("Database ${formatBytes(databaseSizeBytes)} · standby bucket ${standbyBucket ?: "unknown"}")
    appendLine("Usage last copied ${time(lastIngestedAtMillis)}")
    appendLine()
    appendLine("Background jobs")
    if (workers.isEmpty()) appendLine("  no runs recorded yet")
    workers.forEach { w ->
        appendLine(
            "  ${w.name}: last ${w.lastOutcome?.name?.lowercase() ?: "-"} ${time(w.lastRunMillis)}; " +
                "last success ${time(w.lastSuccessMillis)}; last failure ${time(w.lastFailureMillis)}" +
                (w.lastError?.let { " ($it)" } ?: ""),
        )
    }
    appendLine()
    appendLine("Process exits (Android)")
    if (exits.isEmpty()) appendLine("  none recorded")
    exits.forEach { appendLine("  ${time(it.timeMillis)} ${it.reason}") }
    appendLine()
    appendLine("Crashes")
    if (crashes.isEmpty()) appendLine("  none recorded")
    crashes.forEach { c ->
        appendLine("  ${time(c.timeMillis)} on ${c.thread}")
        c.trace.lines().forEach { appendLine("    $it") }
    }
    appendLine()
    appendLine("Database copies on this phone")
    if (copies.isEmpty()) appendLine("  none")
    copies.forEach {
        appendLine("  ${it.kind.name.lowercase()} ${time(it.createdAtMillis)} ${formatBytes(it.sizeBytes)}")
    }
}

/** "2.4 MB", "830 KB". */
fun formatBytes(bytes: Long): String = when {
    bytes >= MB -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / MB.toDouble())
    bytes >= KB -> "${bytes / KB} KB"
    else -> "$bytes B"
}

private const val KB = 1024L
private const val MB = KB * 1024
private val REPORT_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
