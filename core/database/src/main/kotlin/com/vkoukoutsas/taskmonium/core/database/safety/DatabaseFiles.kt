package com.vkoukoutsas.taskmonium.core.database.safety

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopy
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopyKind
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * D-2 data safety: the database file and the copies kept next to it.
 *
 * Copies live in `noBackupFilesDir/db-copies`, so Android cloud backup neither uploads them (25 MB quota) nor
 * restores them onto a new phone. Names are `<kind>-<yyyyMMdd-HHmmss>.db`; the kind for an upgrade copy carries the
 * schema version (`before-upgrade-v4-…`).
 */
@Suppress("TooManyFunctions") // every file operation on the database and its copies, kept in one place
object DatabaseFiles {
    const val NAME = "taskmonium.db"

    /** The schema version this build opens (must match `TaskmoniumDatabase`). */
    const val CURRENT_VERSION = 15

    private val SIDE_FILES = listOf("-wal", "-shm", "-journal")
    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)
    private val COPY_NAME = Regex("""^(.+)-(\d{8}-\d{6})(?:-(\d+))?$""")
    private const val KEEP_PER_KIND = 2
    private const val KEEP_DAMAGED = 3

    fun databaseFile(context: Context): File = context.getDatabasePath(NAME)

    fun copiesDir(context: Context): File = File(context.noBackupFilesDir, "db-copies").apply { mkdirs() }

    /** Size of the database with its write-ahead log, as Android backup would see it. */
    fun sizeBytes(context: Context): Long {
        val db = databaseFile(context)
        return db.length() + File(db.path + "-wal").length()
    }

    fun listCopies(context: Context): List<DatabaseCopy> = copiesDir(context)
        .listFiles { f -> f.isFile && f.name.endsWith(".db") }
        .orEmpty()
        .sortedByDescending { sortKey(it) }
        .mapNotNull { parse(it) }

    fun copyFile(context: Context, name: String): File? =
        File(copiesDir(context), name).takeIf { it.isFile && it.name.endsWith(".db") && !name.contains('/') }

    /** A fresh file name in the copies folder for [kind]. */
    fun newCopyFile(context: Context, kind: DatabaseCopyKind, schemaVersion: Int? = null): File =
        newCopyFile(context, kind, schemaVersion, LocalDateTime.now())

    internal fun newCopyFile(
        context: Context,
        kind: DatabaseCopyKind,
        schemaVersion: Int? = null,
        now: LocalDateTime,
    ): File {
        val prefix = when (kind) {
            DatabaseCopyKind.BEFORE_UPGRADE -> "before-upgrade-v${schemaVersion ?: 0}"
            DatabaseCopyKind.DAMAGED -> "damaged"
            DatabaseCopyKind.BEFORE_RESTORE -> "before-restore"
        }
        return uniqueCopyFile(copiesDir(context), "$prefix-${now.format(STAMP)}")
    }

    /**
     * RES-02: called before Room opens the database. When the file on disk has an older schema version than this
     * build, it is copied first, so a failed migration can be redone from the copy by a fixed release. The copy is
     * folded into one file (no write-ahead log), so it can be saved and restored like a backup.
     */
    fun copyBeforeUpgrade(context: Context, targetVersion: Int = CURRENT_VERSION) =
        copyBeforeUpgrade(context, targetVersion, ::foldWal)

    @Suppress("ReturnCount") // no file, a new database, or already current: nothing to copy
    internal fun copyBeforeUpgrade(
        context: Context,
        targetVersion: Int = CURRENT_VERSION,
        fold: (File) -> Unit,
    ) {
        val db = databaseFile(context)
        if (!db.isFile) return
        val version = runCatching { readVersion(db) }.getOrNull() ?: return
        if (version <= 0 || version >= targetVersion) return
        val target = newCopyFile(context, DatabaseCopyKind.BEFORE_UPGRADE, version)
        runCatching {
            db.copyTo(target, overwrite = true)
            val wal = File(db.path + "-wal")
            if (wal.isFile) wal.copyTo(File(target.path + "-wal"), overwrite = true)
            fold(target)
            prune(context, "before-upgrade-", KEEP_PER_KIND)
        }.onFailure { deleteWithSideFiles(target) }
    }

    /**
     * RES-01: moves a damaged database and its side files into the copies folder instead of deleting them. The
     * framework then creates an empty database, but the old file stays for a later salvage or export.
     */
    fun moveAside(context: Context, damaged: File) {
        val target = newCopyFile(context, DatabaseCopyKind.DAMAGED)
        move(damaged, target)
        SIDE_FILES.forEach { suffix -> move(File(damaged.path + suffix), File(target.path + suffix)) }
        prune(context, "damaged-", KEEP_DAMAGED)
    }

    /** Keeps the newest [keep] copies whose name starts with [prefix]. */
    fun prune(context: Context, prefix: String, keep: Int = KEEP_PER_KIND) {
        copiesDir(context).listFiles { f -> f.name.startsWith(prefix) && f.name.endsWith(".db") }
            .orEmpty()
            .sortedByDescending { sortKey(it) }
            .drop(keep.coerceAtLeast(0))
            .forEach { old -> deleteWithSideFiles(old) }
    }

    /** The `user_version` of a database file, read without Room. */
    fun readVersion(file: File): Int = SQLiteDatabase.openDatabase(
        file.path,
        null,
        SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
    ).use { it.version }

    /** Writes the write-ahead log into the main file and drops it, so [file] is complete on its own. */
    fun foldWal(file: File) {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
        }
        SIDE_FILES.forEach { File(file.path + it).delete() }
    }

    private fun uniqueCopyFile(dir: File, base: String): File {
        val first = File(dir, "$base.db")
        if (!existsAny(first)) return first
        var counter = 1
        while (true) {
            val candidate = File(dir, "$base-$counter.db")
            if (!existsAny(candidate)) return candidate
            counter++
        }
    }

    private fun existsAny(file: File): Boolean =
        file.exists() || SIDE_FILES.any { File(file.path + it).exists() }

    private fun deleteWithSideFiles(file: File) {
        file.delete()
        SIDE_FILES.forEach { File(file.path + it).delete() }
    }

    private fun move(from: File, to: File) {
        if (!from.exists()) return
        if (!from.renameTo(to)) {
            from.copyTo(to, overwrite = true)
            from.delete()
        }
    }

    private fun parse(file: File): DatabaseCopy? {
        val parts = parseNameParts(file) ?: return null
        val millis = parts.createdAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val size = file.length() + File(file.path + "-wal").length()
        return when {
            parts.prefix.startsWith("before-upgrade-v") -> DatabaseCopy(
                file.name,
                DatabaseCopyKind.BEFORE_UPGRADE,
                millis,
                size,
                schemaVersion = parts.schemaVersion,
            )

            parts.prefix == "damaged" -> DatabaseCopy(file.name, DatabaseCopyKind.DAMAGED, millis, size)

            parts.prefix == "before-restore" -> DatabaseCopy(file.name, DatabaseCopyKind.BEFORE_RESTORE, millis, size)

            else -> null
        }
    }

    private fun sortKey(file: File): CopySortKey {
        val parts = parseNameParts(file) ?: return CopySortKey(
            hasParts = false,
            createdAt = LocalDateTime.MIN,
            schemaVersion = 0,
            collisionIndex = 0,
            name = file.name,
        )
        return CopySortKey(
            hasParts = true,
            createdAt = parts.createdAt,
            schemaVersion = parts.schemaVersion ?: 0,
            collisionIndex = parts.collisionIndex,
            name = file.name,
        )
    }

    @Suppress("ReturnCount")
    private fun parseNameParts(file: File): NameParts? {
        val base = file.name.removeSuffix(".db")
        val match = COPY_NAME.matchEntire(base) ?: return null
        val prefix = match.groupValues[1]
        val createdAt = runCatching { LocalDateTime.parse(match.groupValues[2], STAMP) }.getOrNull() ?: return null
        val collisionIndex = match.groupValues[3].toIntOrNull() ?: 0
        val schemaVersion = if (prefix.startsWith("before-upgrade-v")) {
            prefix.removePrefix("before-upgrade-v").substringBefore('-').toIntOrNull()
        } else {
            null
        }
        return NameParts(prefix, createdAt, schemaVersion, collisionIndex)
    }

    private data class NameParts(
        val prefix: String,
        val createdAt: LocalDateTime,
        val schemaVersion: Int?,
        val collisionIndex: Int,
    )

    private data class CopySortKey(
        val hasParts: Boolean,
        val createdAt: LocalDateTime,
        val schemaVersion: Int,
        val collisionIndex: Int,
        val name: String,
    ) : Comparable<CopySortKey> {
        override fun compareTo(other: CopySortKey): Int = compareValuesBy(
            this,
            other,
            { it.hasParts },
            { it.createdAt },
            { it.schemaVersion },
            { it.collisionIndex },
            { it.name },
        )
    }
}
