package com.vkoukoutsas.taskmonium.core.portability

import kotlinx.serialization.json.Json

/** Names and constants of the export format (docs/EXPORT_FORMAT.md). Changing any of them is a format change (§7). */
object ExportFormat {
    const val NAME = "taskmonium-export"

    /** The version this code writes and the highest it reads. */
    const val VERSION = 1

    const val KIND_ARCHIVE = "archive"
    const val KIND_MIRROR = "mirror"

    const val MANIFEST = "manifest.json"
    const val APPS = "apps.json"
    const val CATEGORIES = "categories.json"
    const val RULES = "rules.json"
    const val GOAL_ENTRIES = "goal_entries.csv"
    const val SESSIONS_DIR = "sessions/"

    val SESSION_COLUMNS = listOf("device_id", "package_name", "start_ms", "end_ms", "day")
    val GOAL_ENTRY_COLUMNS = listOf("uid", "rule_uid", "day", "logged_at_ms", "amount", "note")

    /** `sessions/2026-11.csv`. */
    private val SESSION_FILE = Regex("""sessions/(\d{4})-(\d{2})\.csv""")

    fun sessionFile(month: java.time.YearMonth): String = "%s%04d-%02d.csv".format(
        java.util.Locale.ROOT,
        SESSIONS_DIR,
        month.year,
        month.monthValue,
    )

    /** The month of a session file name, null for any other name. */
    fun sessionMonth(name: String): java.time.YearMonth? = SESSION_FILE.matchEntire(name)?.let {
        runCatching { java.time.YearMonth.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }.getOrNull()
    }

    /** Pretty, stable output; unknown fields are ignored on read (§7 additive changes). */
    val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        encodeDefaults = true
        explicitNulls = true
        ignoreUnknownKeys = true
    }
}

/** An archive that is not a valid export: damaged, from a newer version, too large, or inconsistent. */
class ExportFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)
