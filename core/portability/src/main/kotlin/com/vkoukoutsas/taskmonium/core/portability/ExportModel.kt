package com.vkoukoutsas.taskmonium.core.portability

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import java.time.LocalDate

// The JSON files of format v1 (docs/EXPORT_FORMAT.md §3, §5). Times are ISO-8601 strings: instants in UTC
// ("2026-11-30T21:15:03Z"), local days as "2026-11-30". Unknown fields are ignored on read.

@Serializable
data class Manifest(
    val format: String = ExportFormat.NAME,
    val formatVersion: Int = ExportFormat.VERSION,
    val exportedAt: String,
    val kind: String = ExportFormat.KIND_ARCHIVE,
    val app: AppInfo,
    val sourceDevice: SourceDevice,
    val devices: List<DeviceEntry>,
    /** Local days with sessions (inclusive); null when there are none. */
    val range: DayRange? = null,
    /** Windows in which the export holds every session a device recorded (§3.1). */
    val coverage: List<Coverage> = emptyList(),
    /** Every data file with its hash; a file not listed here is ignored. Filled in by [ArchiveWriter.finish]. */
    val files: Map<String, FileEntry> = emptyMap(),
    /** null in v1 (no encryption yet, DATA-12). */
    val encryption: JsonElement? = null,
)

@Serializable
data class AppInfo(val applicationId: String, val versionName: String, val dbSchemaVersion: Int)

@Serializable
data class SourceDevice(val id: String, val label: String, val model: String, val sdkInt: Int, val timeZone: String)

@Serializable
data class DeviceEntry(val id: String, val label: String, val aliasOf: String? = null)

@Serializable
data class DayRange(val firstDay: String, val lastDay: String)

/** From [from] (inclusive) to [to] (exclusive), instants, the export holds all of device [deviceId]'s sessions. */
@Serializable
data class Coverage(val deviceId: String, val from: String, val to: String)

@Serializable
data class FileEntry(val sha256: String, val bytes: Long, val rows: Int? = null)

@Serializable
data class ExportedApp(
    val packageName: String,
    val label: String,
    val categoryUid: String? = null,
    /** Effective value: hidden from totals. */
    val hidden: Boolean,
    /** The user's own choice; null = the default for this app. */
    val hiddenByUser: Boolean? = null,
    val systemCategory: String,
    val installed: Boolean,
    val firstSeen: String,
)

@Serializable
data class ExportedCategory(
    val uid: String,
    val name: String,
    /** `#AARRGGBB`. */
    val colorArgb: String,
    val iconKey: String? = null,
    val sortOrder: Int = 0,
)

@Serializable
data class ExportedRule(
    val uid: String,
    val target: RuleTarget,
    /** LIMIT | MAX_GOAL | MIN_GOAL. */
    val type: String,
    /** SCREEN_TIME | STEPS | ACTIVITY_MINUTES | ACTIVITY_SESSIONS | CUSTOM | COMBINED. */
    val metric: String,
    /**
     * For the whole period (for each day or week with [repeatUnit]), in the metric's unit: minutes, steps, sessions, or
     * the custom goal's unit.
     */
    val amount: Int,
    val period: RulePeriod,
    /** MON..SUN. */
    val activeDays: List<String>,
    val enabled: Boolean,
    val custom: CustomGoal? = null,
    val icon: String? = null,
    /** Minute of the day for the reminder; null = a random time in the shared window. */
    val reminderMinute: Int? = null,
    /** Instant; null = active. */
    val archivedAt: String? = null,
    /** CMB-06: a COMBINED goal's parts, by goal uid, "either" first. Empty for other goals. */
    val parts: List<String> = emptyList(),
    /** CMB-06: made only as a part of a combined goal; not shown on its own. */
    val partOnly: Boolean = false,
    /** CMB-07: DAY | WEEK: met on [repeatCount] days or weeks of the period, [amount] being for each; null = once. */
    val repeatUnit: String? = null,
    val repeatCount: Int? = null,
)

@Serializable
data class RuleTarget(
    /** APP | CATEGORY | TOTAL | FITNESS | CUSTOM | COMBINED. */
    val type: String,
    val packageName: String? = null,
    val categoryUid: String? = null,
    /** The target's name when last saved (a custom goal's name, or a deleted category's). */
    val label: String? = null,
    /** FITNESS: WALKING_HIKING | CYCLING, null = any tracked activity. */
    val activity: String? = null,
)

@Serializable
data class RulePeriod(
    /** DAY | WEEK | MONTH | YEAR | CUSTOM | ONCE. */
    val type: String,
    val startDay: String? = null,
    val endDay: String? = null,
)

@Serializable
data class CustomGoal(
    /** CHECK | AMOUNT. */
    val kind: String,
    val unit: String? = null,
    val step: Int = 1,
)

/** One row of `sessions/YYYY-MM.csv`. */
data class SessionRow(
    val deviceId: String,
    val packageName: String,
    val startMs: Long,
    val endMs: Long,
    val day: LocalDate,
)

/** One row of `goal_entries.csv`: something logged by hand for a custom goal. */
data class GoalEntryRow(
    val uid: String,
    val ruleUid: String,
    val day: LocalDate,
    val loggedAtMs: Long,
    val amount: Int,
    val note: String? = null,
)

/** One row of `rule_results.csv` (GOAL-10): how one window of one goal ended. Amounts are in base units. */
data class RuleResultRow(
    val ruleUid: String,
    /** PERIOD | DAY | WEEK. */
    val unit: String,
    val firstDay: LocalDate,
    val lastDay: LocalDate,
    /** MET | NOT_MET | RESPECTED | OVER | NO_DATA | PAUSED | INACTIVE. */
    val status: String,
    val amount: Long?,
    val target: Long?,
    val metByPartUid: String?,
    /** FINAL | BACKFILL | RECALC. */
    val source: String,
    val computedAtMs: Long,
    /** The goal's definition when the result was made, as JSON. */
    val definition: String,
)

/** ACH-06: an earned achievement; names are copied, so it reads well without its goal, category or group. */
@Serializable
data class ExportedAchievement(
    val uid: String,
    /** COMPLETIONS | PERFECT_DAYS | PERFECT_WEEKS | PERFECT_MONTHS | PERFECT_RUN | STREAK. */
    val kind: String,
    /** RULE | SCREEN_TIME | FITNESS | PERSONAL | COMBINED | CATEGORY | GROUP | TOTAL. */
    val scope: String,
    val threshold: Int,
    val earnedDay: String,
    val earnedAt: String,
    /** FINAL | BACKFILL | RECALC. */
    val source: String,
    val ruleUid: String? = null,
    val ruleName: String? = null,
    /** Category uid or group uid. */
    val scopeRef: String? = null,
    val scopeName: String? = null,
)

/** ACH-07: a goal group with its goals' uids. */
@Serializable
data class ExportedGoalGroup(
    val uid: String,
    val name: String,
    val icon: String? = null,
    val createdAt: String,
    val ruleUids: List<String> = emptyList(),
)

/** DNT-09: an app whose detail the exporting phone no longer stores, and since when ([effectiveAt], an instant). */
@Serializable
data class ExportedTrackingPolicy(
    val packageName: String,
    /** DAILY_TOTALS, EXCLUDE or TRACKED (tracked again, no detail before [effectiveAt]). */
    val mode: String,
    val effectiveAt: String,
)

/** DNT-09: one kept daily total ("Other") of a not-tracked app on a recorded day. */
data class UntrackedDayRow(val deviceId: String, val packageName: String, val day: LocalDate, val foregroundMs: Long)

/** FIT-16: one hour of a Health Connect metric ("steps"), keyed by the UTC instant the hour starts. */
data class FitnessHourRow(val metric: String, val startMs: Long, val value: Double)

/** FIT-16: an activity session as Health Connect gave it; [hiddenAtMs] when the user hid it (FIT-19). */
data class ActivitySessionExportRow(
    val hcId: String,
    val startMs: Long,
    val endMs: Long,
    val zoneOffsetSeconds: Int?,
    val endZoneOffsetSeconds: Int?,
    val hcType: Int,
    val activity: String,
    val title: String?,
    val sourcePackage: String,
    val recordingMethod: Int?,
    val activeMs: Long,
    val lastModifiedMs: Long,
    val notes: String?,
    val deviceType: Int?,
    val hasRoute: Boolean,
    val plannedSessionId: String?,
    val deletedInHcMs: Long?,
    val hiddenAtMs: Long?,
)

/** FIT-16: a value of an activity session ("steps"). */
data class ActivityValueRow(val hcId: String, val metric: String, val value: Double)

/** FIT-16: the fitness files of an archive (empty when it has none). */
data class FitnessTables(
    val hours: List<FitnessHourRow> = emptyList(),
    val sessions: List<ActivitySessionExportRow> = emptyList(),
    val values: List<ActivityValueRow> = emptyList(),
) {
    val isEmpty: Boolean get() = hours.isEmpty() && sessions.isEmpty() && values.isEmpty()
}

/** HCD-16: a Health Connect record (weight, heart rate, ...); [payload] is its JSON detail. */
data class HealthRecordExportRow(
    val hcId: String,
    val recordType: String,
    val startMs: Long,
    val endMs: Long,
    val startZoneOffsetSeconds: Int?,
    val endZoneOffsetSeconds: Int?,
    val sourcePackage: String,
    val recordingMethod: Int?,
    val deviceType: Int?,
    val title: String?,
    val notes: String?,
    val payload: String?,
    val lastModifiedMs: Long,
    val deletedInHcMs: Long?,
)

/** HCD-16: a field of a health record, a number or a text. */
data class HealthValueRow(val hcId: String, val field: String, val numValue: Double?, val textValue: String?)

/** HCD-16: a sleep session. */
data class SleepSessionExportRow(
    val hcId: String,
    val startMs: Long,
    val endMs: Long,
    val startZoneOffsetSeconds: Int?,
    val endZoneOffsetSeconds: Int?,
    val title: String?,
    val notes: String?,
    val sourcePackage: String,
    val recordingMethod: Int?,
    val deviceType: Int?,
    val lastModifiedMs: Long,
    val deletedInHcMs: Long?,
)

/** HCD-16: a stage of a sleep session (Health Connect's stage number). */
data class SleepStageRow(val hcId: String, val startMs: Long, val endMs: Long, val stage: Int)

/** HCD-16: the health files of an archive (empty when it has none). */
data class HealthTables(
    val records: List<HealthRecordExportRow> = emptyList(),
    val values: List<HealthValueRow> = emptyList(),
    val sleep: List<SleepSessionExportRow> = emptyList(),
    val stages: List<SleepStageRow> = emptyList(),
) {
    val isEmpty: Boolean get() = records.isEmpty() && values.isEmpty() && sleep.isEmpty() && stages.isEmpty()
}

/** Everything a valid archive holds, after [ArchiveReader] has checked it. */
data class ExportArchive(
    val manifest: Manifest,
    val apps: List<ExportedApp>,
    val categories: List<ExportedCategory>,
    val rules: List<ExportedRule>,
    val sessions: List<SessionRow>,
    val goalEntries: List<GoalEntryRow>,
    val ruleResults: List<RuleResultRow> = emptyList(),
    val achievements: List<ExportedAchievement> = emptyList(),
    val goalGroups: List<ExportedGoalGroup> = emptyList(),
    val untracked: List<ExportedTrackingPolicy> = emptyList(),
    val untrackedDaily: List<UntrackedDayRow> = emptyList(),
    val fitness: FitnessTables = FitnessTables(),
    val health: HealthTables = HealthTables(),
)
