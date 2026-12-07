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

    /** Additive in v1 (§7): stored goal results (GOAL-10), achievements (ACH-06) and goal groups (ACH-07). */
    const val RULE_RESULTS = "rule_results.csv"
    const val ACHIEVEMENTS = "achievements.json"
    const val GOAL_GROUPS = "goal_groups.json"

    /** Additive in v1 (Â§7, DNT-09): tracking policies and kept daily totals of not-tracked apps. */
    const val UNTRACKED = "untracked.json"
    const val UNTRACKED_DAILY = "untracked_daily.csv"
    val UNTRACKED_DAILY_COLUMNS = listOf("device_id", "package_name", "day", "foreground_ms")
    const val SESSIONS_DIR = "sessions/"

    /** Additive in v1 (§7, FIT-16): Health Connect's hourly totals and activity sessions as this phone stored them. */
    const val FITNESS_HOURLY = "fitness_hourly.csv"
    const val ACTIVITY_SESSIONS = "activity_sessions.csv"
    const val ACTIVITY_VALUES = "activity_session_values.csv"
    val FITNESS_HOURLY_COLUMNS = listOf("metric", "start_ms", "value")
    val ACTIVITY_SESSION_COLUMNS = listOf(
        "hc_id",
        "start_ms",
        "end_ms",
        "zone_offset_s",
        "end_zone_offset_s",
        "hc_type",
        "activity",
        "title",
        "source_package",
        "recording_method",
        "active_ms",
        "last_modified_ms",
        "notes",
        "device_type",
        "has_route",
        "planned_session_id",
        "deleted_in_hc_ms",
        "hidden_at_ms",
    )
    val ACTIVITY_VALUE_COLUMNS = listOf("hc_id", "metric", "value")

    /** Additive in v1 (§7, HCD-16): other Health Connect records and sleep; never the sensitive database (H4). */
    const val HEALTH_RECORDS = "health_records.csv"
    const val HEALTH_VALUES = "health_record_values.csv"
    const val SLEEP_SESSIONS = "sleep_sessions.csv"
    const val SLEEP_STAGES = "sleep_stages.csv"
    val HEALTH_RECORD_COLUMNS = listOf(
        "hc_id",
        "record_type",
        "start_ms",
        "end_ms",
        "start_zone_offset_s",
        "end_zone_offset_s",
        "source_package",
        "recording_method",
        "device_type",
        "title",
        "notes",
        "payload",
        "last_modified_ms",
        "deleted_in_hc_ms",
    )
    val HEALTH_VALUE_COLUMNS = listOf("hc_id", "field", "num_value", "text_value")
    val SLEEP_SESSION_COLUMNS = listOf(
        "hc_id",
        "start_ms",
        "end_ms",
        "start_zone_offset_s",
        "end_zone_offset_s",
        "title",
        "notes",
        "source_package",
        "recording_method",
        "device_type",
        "last_modified_ms",
        "deleted_in_hc_ms",
    )
    val SLEEP_STAGE_COLUMNS = listOf("hc_id", "start_ms", "end_ms", "stage")

    val SESSION_COLUMNS = listOf("device_id", "package_name", "start_ms", "end_ms", "day")
    val GOAL_ENTRY_COLUMNS = listOf("uid", "rule_uid", "day", "logged_at_ms", "amount", "note")
    val RULE_RESULT_COLUMNS = listOf(
        "rule_uid",
        "unit",
        "first_day",
        "last_day",
        "status",
        "amount",
        "target",
        "met_by_part_uid",
        "source",
        "computed_at_ms",
        "definition",
    )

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
