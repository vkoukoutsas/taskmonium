package com.vkoukoutsas.taskmonium.core.model

import java.time.Duration
import java.time.LocalDate

/** D-2 / DATA-15 (scaled down): the weekly backup copy to a folder the user chose. */
data class AutoBackupStatus(
    /** The folder's name as the file picker shows it; null = automatic backup is off. */
    val folderName: String? = null,
    val lastBackupAt: Long? = null,
    /** The last try failed (folder gone, permission removed, disk full); the next daily check tries again. */
    val lastFailed: Boolean = false,
) {
    val enabled: Boolean get() = folderName != null
}

/** What one automatic run did. */
sealed interface AutoBackupOutcome {
    data object Off : AutoBackupOutcome
    data object NotDue : AutoBackupOutcome
    data class Saved(val name: String, val sizeBytes: Long) : AutoBackupOutcome
    data class Failed(val reason: String) : AutoBackupOutcome
}

/** File names, due time and retention of automatic backups. Pure, so it is tested on the JVM. */
object AutoBackupPolicy {
    /**
     * Copies of each kind kept in the folder: about a month. Older automatic copies are deleted; other files are never
     * touched.
     */
    const val KEEP = 4

    /**
     * A copy is due a week after the last one. The daily check drifts by up to hours, so half a day of slack keeps the
     * copy on the same weekday instead of slipping a day each week.
     */
    val INTERVAL: Duration = Duration.ofDays(7).minusHours(12)

    private val NAME = Regex("""^taskmonium-auto-(\d{4}-\d{2}-\d{2})\.(db|zip)$""")

    /** The exact database copy, for "Restore from a backup". */
    fun fileName(day: LocalDate): String = "taskmonium-auto-$day.db"

    /** DATA-15: the same day as an export in the open format, for "Import backup" here or on another phone. */
    fun exportFileName(day: LocalDate): String = "taskmonium-auto-$day.zip"

    fun isDue(lastBackupAt: Long?, now: Long): Boolean =
        lastBackupAt == null || now < lastBackupAt || now - lastBackupAt >= INTERVAL.toMillis()

    /**
     * The automatic copies among [names] beyond the newest [keep] of each kind (database, export), oldest last. Other
     * names are left alone.
     */
    fun toDelete(names: Collection<String>, keep: Int = KEEP): List<String> = names
        .mapNotNull { name -> NAME.matchEntire(name)?.let { Triple(name, it.groupValues[1], it.groupValues[2]) } }
        .groupBy { (_, _, kind) -> kind }
        .values
        .flatMap { copies -> copies.sortedByDescending { (_, day) -> day }.drop(keep) }
        .map { (name) -> name }
}
