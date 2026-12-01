package com.vkoukoutsas.taskmonium.core.model

/** Why the app kept a copy of its database on this phone (D-2: RES-01, RES-02, restore). */
enum class DatabaseCopyKind {
    /** Taken before the database was upgraded to a new schema version. */
    BEFORE_UPGRADE,

    /** The database was found damaged; the file was moved aside instead of being deleted. */
    DAMAGED,

    /** Taken before a backup replaced the data. */
    BEFORE_RESTORE,
}

/** A database copy kept in the app's no-backup folder. [name] identifies it for saving or restoring. */
data class DatabaseCopy(
    val name: String,
    val kind: DatabaseCopyKind,
    val createdAtMillis: Long,
    val sizeBytes: Long,
    /** For [DatabaseCopyKind.BEFORE_UPGRADE]: the schema version the copy has. */
    val schemaVersion: Int? = null,
)

/** What a backup file holds, shown before the user confirms a restore. */
data class BackupSummary(
    val schemaVersion: Int,
    val sessionCount: Long,
    val goalCount: Long,
    val firstDay: java.time.LocalDate?,
    val lastDay: java.time.LocalDate?,
    val sizeBytes: Long,
)

/** Outcome of reading a file the user picked as a backup. */
sealed interface BackupCheck {
    data class Valid(val summary: BackupSummary) : BackupCheck

    /** Not a Taskmonium database, damaged, or from a newer app version. [reason] is shown to the user. */
    data class Invalid(val reason: String) : BackupCheck
}
