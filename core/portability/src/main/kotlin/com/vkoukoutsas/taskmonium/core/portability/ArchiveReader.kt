package com.vkoukoutsas.taskmonium.core.portability

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonNull
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * Reads and checks an archive (docs/EXPORT_FORMAT.md §6.1) before anything of it is used:
 *  - bounded: at most [Limits.maxEntries] entries and [Limits.maxTotalBytes] unpacked; names that could escape a
 *    folder or repeat are refused;
 *  - the manifest names this format, a version this code knows, and no encryption;
 *  - every file the manifest lists is present with its SHA-256, size and row count; unlisted files are ignored;
 *  - rows are consistent: sessions end after they start, sit in their month's file, name a listed device, and are
 *    unique by (device_id, package_name, start_ms); categories, rules and entries reference what exists.
 * Unknown JSON fields and CSV columns are ignored (§7). Any failure throws [ExportFormatException].
 */
@Suppress("TooManyFunctions") // one parser per file of the format
class ArchiveReader(private val limits: Limits = Limits()) {

    data class Limits(val maxEntries: Int = DEFAULT_MAX_ENTRIES, val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES)

    private val strings = HashMap<String, String>()

    /** Not thread-safe: one reader per archive at a time. */
    fun read(input: InputStream): ExportArchive {
        strings.clear()
        val entries = unzip(input)
        val manifest = decode(ExportFormat.MANIFEST, entries[ExportFormat.MANIFEST], Manifest.serializer())
            ?: fail("No manifest.json: not a Taskmonium export, or an incomplete one")
        checkHeader(manifest)
        manifest.files.forEach { (name, entry) -> verify(name, entry, entries[name]) }
        val listed = entries.filterKeys { it in manifest.files }

        val categories = decode(ExportFormat.CATEGORIES, listed[ExportFormat.CATEGORIES], CATEGORIES).orEmpty()
        val rules = decode(ExportFormat.RULES, listed[ExportFormat.RULES], RULES).orEmpty()
        val apps = decode(ExportFormat.APPS, listed[ExportFormat.APPS], APPS).orEmpty()
        val sessions = listed.keys.mapNotNull { name -> ExportFormat.sessionMonth(name)?.let { name to it } }
            .sortedBy { it.second }
            .flatMap { (name, month) -> sessions(name, month, listed.getValue(name), manifest) }
        val goalEntries = listed[ExportFormat.GOAL_ENTRIES]?.let { goalEntries(it) }.orEmpty()

        val ruleResults = listed[ExportFormat.RULE_RESULTS]?.let { ruleResults(it, manifest) }.orEmpty()
        val achievements = decode(ExportFormat.ACHIEVEMENTS, listed[ExportFormat.ACHIEVEMENTS], ACHIEVEMENTS).orEmpty()
        val groups = decode(ExportFormat.GOAL_GROUPS, listed[ExportFormat.GOAL_GROUPS], GOAL_GROUPS).orEmpty()
        val untracked = decode(ExportFormat.UNTRACKED, listed[ExportFormat.UNTRACKED], UNTRACKED).orEmpty()
        val untrackedDaily = listed[ExportFormat.UNTRACKED_DAILY]?.let { untrackedDaily(it, manifest) }.orEmpty()
        val fitness = fitness(listed, manifest)
        val health = HealthReader(strings).read(listed, manifest)

        val archive = ExportArchive(
            manifest,
            apps,
            categories,
            rules,
            sessions,
            goalEntries,
            ruleResults,
            achievements,
            groups,
            untracked,
            untrackedDaily,
            fitness,
            health,
        )
        checkReferences(archive)
        return archive
    }

    private fun unzip(input: InputStream): Map<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0L
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    ensure(isSafe(name)) { "Unsafe file name in archive: $name" }
                    ensure(name !in entries) { "$name appears twice in the archive" }
                    ensure(entries.size < limits.maxEntries) { "Too many files in archive" }
                    val bytes = readEntry(zip, limits.maxTotalBytes - total)
                    total += bytes.size
                    if (!entry.isDirectory) entries[name] = bytes
                }
            }
        } catch (e: ZipException) {
            fail("Not a readable zip file", e)
        }
        return entries
    }

    /** The current entry, failing as soon as it passes [budget] bytes (what is left of the total limit). */
    private fun readEntry(zip: ZipInputStream, budget: Long): ByteArray {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        var read = 0L
        while (true) {
            val n = zip.read(buffer)
            if (n < 0) break
            read += n
            ensure(read <= budget) { "Archive is too large to read" }
            bytes.write(buffer, 0, n)
        }
        return bytes.toByteArray()
    }

    private fun isSafe(name: String): Boolean = name.isNotEmpty() && !name.startsWith("/") && '\\' !in name &&
        ':' !in name && name.split('/').none { it == ".." || it == "." }

    private fun checkHeader(manifest: Manifest) {
        ensure(manifest.format == ExportFormat.NAME) { "Not a Taskmonium export" }
        ensure(manifest.formatVersion <= ExportFormat.VERSION) {
            "Made by a newer Taskmonium (format ${manifest.formatVersion}); update the app to read it"
        }
        ensure(manifest.formatVersion >= 1) { "Unknown format version ${manifest.formatVersion}" }
        ensure(manifest.encryption == null || manifest.encryption == JsonNull) {
            "Encrypted exports can't be read by this version"
        }
        instant(manifest.exportedAt)
        val ids = manifest.devices.map { it.id }
        ensure(ids.size == ids.toSet().size) { "A device is listed twice" }
        ensure(manifest.sourceDevice.id in ids) { "The source device isn't listed" }
        manifest.coverage.forEach {
            ensure(it.deviceId in ids) { "Coverage for an unlisted device ${it.deviceId}" }
            ensure(instant(it.from).isBefore(instant(it.to))) { "Empty coverage window" }
        }
    }

    private fun verify(name: String, entry: FileEntry, bytes: ByteArray?) {
        bytes ?: fail("$name is listed but missing")
        ensure(bytes.size.toLong() == entry.bytes) { "$name has the wrong size" }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
        ensure(hash.equals(entry.sha256, ignoreCase = true)) { "$name is damaged (hash)" }
    }

    private fun <T> decode(name: String, bytes: ByteArray?, serializer: KSerializer<T>): T? {
        bytes ?: return null
        return try {
            ExportFormat.json.decodeFromString(serializer, bytes.decodeToString())
        } catch (e: SerializationException) {
            fail("$name is not valid: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            fail("$name is not valid: ${e.message}", e)
        }
    }

    private fun sessions(name: String, month: YearMonth, bytes: ByteArray, manifest: Manifest): List<SessionRow> {
        val devices = manifest.devices.map { it.id }.toSet()
        val rows = csvTable(name, bytes, ExportFormat.SESSION_COLUMNS, manifest.files.getValue(name).rows) { get ->
            SessionRow(
                // Years of history repeat a few hundred package names: one String each, not one per row.
                deviceId = strings.intern(get("device_id")),
                packageName = strings.intern(get("package_name")),
                startMs = long(name, get("start_ms")),
                endMs = long(name, get("end_ms")),
                day = day(name, get("day")),
            )
        }
        rows.forEach {
            ensure(it.packageName.isNotEmpty()) { "$name: a session has no package name" }
            ensure(it.endMs > it.startMs) { "$name: a session ends before it starts" }
            ensure(YearMonth.from(it.day) == month) { "$name: a session on ${it.day}" }
            ensure(it.deviceId in devices) { "$name: unlisted device ${it.deviceId}" }
        }
        return rows
    }

    private fun goalEntries(bytes: ByteArray): List<GoalEntryRow> {
        val name = ExportFormat.GOAL_ENTRIES
        return csvTable(name, bytes, ExportFormat.GOAL_ENTRY_COLUMNS, null) { get ->
            GoalEntryRow(
                uid = get("uid"),
                ruleUid = get("rule_uid"),
                day = day(name, get("day")),
                loggedAtMs = long(name, get("logged_at_ms")),
                amount = get("amount").toIntOrNull() ?: fail("$name: bad amount"),
                note = get("note").ifEmpty { null },
            )
        }
    }

    private fun untrackedDaily(bytes: ByteArray, manifest: Manifest): List<UntrackedDayRow> {
        val name = ExportFormat.UNTRACKED_DAILY
        val expected = manifest.files.getValue(name).rows
        return csvTable(name, bytes, ExportFormat.UNTRACKED_DAILY_COLUMNS, expected) { get ->
            UntrackedDayRow(
                deviceId = strings.intern(get("device_id")),
                packageName = strings.intern(get("package_name")),
                day = day(name, get("day")),
                foregroundMs = long(name, get("foreground_ms")),
            )
        }.onEach { ensure(it.foregroundMs in 0..DAY_MS) { "$name: a day total outside 0..24 h" } }
    }

    /** FIT-16: the fitness files; sessions end after they start, values name an exported session. */
    private fun fitness(listed: Map<String, ByteArray>, manifest: Manifest): FitnessTables {
        fun <T> read(name: String, columns: List<String>, row: ((String) -> String) -> T): List<T> =
            listed[name]?.let { csvTable(name, it, columns, manifest.files.getValue(name).rows, row) }.orEmpty()
        val hourly = ExportFormat.FITNESS_HOURLY
        val hours = read(hourly, ExportFormat.FITNESS_HOURLY_COLUMNS) { get ->
            FitnessHourRow(strings.intern(get("metric")), long(hourly, get("start_ms")), double(hourly, get("value")))
        }
        val sessions = read(ExportFormat.ACTIVITY_SESSIONS, ExportFormat.ACTIVITY_SESSION_COLUMNS) { activity(it) }
        val valueFile = ExportFormat.ACTIVITY_VALUES
        val values = read(valueFile, ExportFormat.ACTIVITY_VALUE_COLUMNS) { get ->
            ActivityValueRow(get("hc_id"), strings.intern(get("metric")), double(valueFile, get("value")))
        }
        unique("fitness hour", hours.map { it.metric to it.startMs })
        val ids = unique("activity session", sessions.map { it.hcId })
        sessions.forEach { ensure(it.endMs >= it.startMs) { "Activity session ${it.hcId} ends before it starts" } }
        unique("activity value", values.map { it.hcId to it.metric })
        values.forEach { ensure(it.hcId in ids) { "$valueFile: a value of a session that isn't exported" } }
        return FitnessTables(hours, sessions, values)
    }

    private fun activity(get: (String) -> String): ActivitySessionExportRow {
        val name = ExportFormat.ACTIVITY_SESSIONS
        fun optLong(column: String) = get(column).ifEmpty { null }?.let { long(name, it) }
        fun optInt(column: String) = optLong(column)?.toInt()
        return ActivitySessionExportRow(
            hcId = get("hc_id").also { ensure(it.isNotEmpty()) { "$name: a session has no id" } },
            startMs = long(name, get("start_ms")),
            endMs = long(name, get("end_ms")),
            zoneOffsetSeconds = optInt("zone_offset_s"),
            endZoneOffsetSeconds = optInt("end_zone_offset_s"),
            hcType = long(name, get("hc_type")).toInt(),
            activity = strings.intern(get("activity")),
            title = get("title").ifEmpty { null },
            sourcePackage = strings.intern(get("source_package")),
            recordingMethod = optInt("recording_method"),
            activeMs = long(name, get("active_ms")),
            lastModifiedMs = long(name, get("last_modified_ms")),
            notes = get("notes").ifEmpty { null },
            deviceType = optInt("device_type"),
            hasRoute = get("has_route") == "1",
            plannedSessionId = get("planned_session_id").ifEmpty { null },
            deletedInHcMs = optLong("deleted_in_hc_ms"),
            hiddenAtMs = optLong("hidden_at_ms"),
        )
    }

    private fun ruleResults(bytes: ByteArray, manifest: Manifest): List<RuleResultRow> {
        val name = ExportFormat.RULE_RESULTS
        val expected = manifest.files.getValue(name).rows
        return csvTable(name, bytes, ExportFormat.RULE_RESULT_COLUMNS, expected) { get ->
            RuleResultRow(
                ruleUid = strings.intern(get("rule_uid")),
                unit = strings.intern(get("unit")),
                firstDay = day(name, get("first_day")),
                lastDay = day(name, get("last_day")),
                status = strings.intern(get("status")),
                amount = get("amount").ifEmpty { null }?.let { long(name, it) },
                target = get("target").ifEmpty { null }?.let { long(name, it) },
                metByPartUid = get("met_by_part_uid").ifEmpty { null },
                source = strings.intern(get("source")),
                computedAtMs = long(name, get("computed_at_ms")),
                definition = get("definition"),
            )
        }.onEach { ensure(it.firstDay <= it.lastDay) { "$name: a window ends before it starts" } }
    }

    private fun checkReferences(archive: ExportArchive) {
        val categoryUids = unique("category", archive.categories.map { it.uid })
        val ruleUids = unique("rule", archive.rules.map { it.uid })
        unique("app", archive.apps.map { it.packageName })
        unique("goal entry", archive.goalEntries.map { it.uid })
        unique("session", archive.sessions.map { Triple(it.deviceId, it.packageName, it.startMs) })
        archive.apps.forEach {
            ensure(it.categoryUid == null || it.categoryUid in categoryUids) {
                "App ${it.packageName} is in a category that isn't exported"
            }
            instant(it.firstSeen)
        }
        archive.categories.forEach { parseArgbColor(it.colorArgb) }
        archive.rules.forEach { rule ->
            val uid = rule.target.categoryUid
            ensure(uid == null || uid in categoryUids) { "A rule's category isn't exported" }
            rule.period.startDay?.let { day(ExportFormat.RULES, it) }
            rule.period.endDay?.let { day(ExportFormat.RULES, it) }
            rule.archivedAt?.let { instant(it) }
        }
        archive.goalEntries.forEach {
            ensure(it.ruleUid in ruleUids) { "A goal entry's goal isn't exported" }
        }
        // Results and achievements may name deleted goals (they outlive them); groups name exported goals only.
        unique("goal result", archive.ruleResults.map { Triple(it.ruleUid, it.unit, it.firstDay) })
        unique("achievement", archive.achievements.map { it.uid })
        archive.achievements.forEach {
            day(ExportFormat.ACHIEVEMENTS, it.earnedDay)
            instant(it.earnedAt)
        }
        unique("goal group", archive.goalGroups.map { it.uid })
        archive.goalGroups.forEach { group ->
            instant(group.createdAt)
            ensure(
                group.ruleUids.all {
                    it in ruleUids
                },
            ) { "Goal group ${group.name} names a goal that isn't exported" }
        }
        unique("not-tracked app", archive.untracked.map { it.packageName })
        archive.untracked.forEach {
            ensure(it.mode in POLICY_MODES) { "${ExportFormat.UNTRACKED}: unknown mode ${it.mode}" }
            instant(it.effectiveAt)
        }
        unique("kept daily total", archive.untrackedDaily.map { Triple(it.deviceId, it.packageName, it.day) })
        archive.manifest.range?.let {
            ensure(day(ExportFormat.MANIFEST, it.firstDay) <= day(ExportFormat.MANIFEST, it.lastDay)) {
                "manifest.json: range ends before it starts"
            }
        }
    }

    private companion object {
        const val BUFFER = 64 * 1024
        const val DEFAULT_MAX_ENTRIES = 2_000
        const val DEFAULT_MAX_TOTAL_BYTES = 256L * 1024 * 1024
        val APPS = ListSerializer(ExportedApp.serializer())
        val CATEGORIES = ListSerializer(ExportedCategory.serializer())
        val RULES = ListSerializer(ExportedRule.serializer())
        val ACHIEVEMENTS = ListSerializer(ExportedAchievement.serializer())
        val GOAL_GROUPS = ListSerializer(ExportedGoalGroup.serializer())
        val UNTRACKED = ListSerializer(ExportedTrackingPolicy.serializer())
        val POLICY_MODES = setOf("DAILY_TOTALS", "EXCLUDE", "TRACKED")
        const val DAY_MS = 25L * 60 * 60 * 1000 // a 25-hour day at a DST change
    }
}

/** HCD-16: reads and checks the health files; values and stages name an exported record or sleep session. */
private class HealthReader(private val strings: HashMap<String, String>) {
    fun read(listed: Map<String, ByteArray>, manifest: Manifest): HealthTables {
        fun <T> rows(name: String, columns: List<String>, row: (Row) -> T): List<T> = listed[name]?.let { bytes ->
            csvTable(name, bytes, columns, manifest.files.getValue(name).rows) { get -> row(Row(name, get)) }
        }.orEmpty()
        val records = rows(ExportFormat.HEALTH_RECORDS, ExportFormat.HEALTH_RECORD_COLUMNS) { record(it) }
        val values = rows(ExportFormat.HEALTH_VALUES, ExportFormat.HEALTH_VALUE_COLUMNS) {
            HealthValueRow(it.text("hc_id"), it.interned("field"), it.optDouble("num_value"), it.optText("text_value"))
        }
        val sleep = rows(ExportFormat.SLEEP_SESSIONS, ExportFormat.SLEEP_SESSION_COLUMNS) { sleep(it) }
        val stages = rows(ExportFormat.SLEEP_STAGES, ExportFormat.SLEEP_STAGE_COLUMNS) {
            SleepStageRow(it.text("hc_id"), it.long("start_ms"), it.long("end_ms"), it.long("stage").toInt())
        }
        val recordIds = unique("health record", records.map { it.hcId })
        val sleepIds = unique("sleep session", sleep.map { it.hcId })
        unique("health value", values.map { it.hcId to it.field })
        unique("sleep stage", stages.map { it.hcId to it.startMs })
        ensure(values.all { it.hcId in recordIds }) { "A health value's record isn't exported" }
        ensure(stages.all { it.hcId in sleepIds }) { "A sleep stage's session isn't exported" }
        ensure(records.all { it.endMs >= it.startMs } && sleep.all { it.endMs >= it.startMs }) {
            "A health record or sleep session ends before it starts"
        }
        return HealthTables(records, values, sleep, stages)
    }

    private fun record(row: Row) = HealthRecordExportRow(
        hcId = row.id(),
        recordType = row.interned("record_type"),
        startMs = row.long("start_ms"),
        endMs = row.long("end_ms"),
        startZoneOffsetSeconds = row.optInt("start_zone_offset_s"),
        endZoneOffsetSeconds = row.optInt("end_zone_offset_s"),
        sourcePackage = row.interned("source_package"),
        recordingMethod = row.optInt("recording_method"),
        deviceType = row.optInt("device_type"),
        title = row.optText("title"),
        notes = row.optText("notes"),
        payload = row.optText("payload"),
        lastModifiedMs = row.long("last_modified_ms"),
        deletedInHcMs = row.optLong("deleted_in_hc_ms"),
    )

    private fun sleep(row: Row) = SleepSessionExportRow(
        hcId = row.id(),
        startMs = row.long("start_ms"),
        endMs = row.long("end_ms"),
        startZoneOffsetSeconds = row.optInt("start_zone_offset_s"),
        endZoneOffsetSeconds = row.optInt("end_zone_offset_s"),
        title = row.optText("title"),
        notes = row.optText("notes"),
        sourcePackage = row.interned("source_package"),
        recordingMethod = row.optInt("recording_method"),
        deviceType = row.optInt("device_type"),
        lastModifiedMs = row.long("last_modified_ms"),
        deletedInHcMs = row.optLong("deleted_in_hc_ms"),
    )

    private inner class Row(val file: String, val get: (String) -> String) {
        fun text(column: String) = get(column)
        fun id() = get("hc_id").also { ensure(it.isNotEmpty()) { "$file: a row has no id" } }
        fun interned(column: String) = strings.intern(get(column))
        fun optText(column: String) = get(column).ifEmpty { null }
        fun long(column: String) = long(file, get(column))
        fun optLong(column: String) = optText(column)?.let { long(file, it) }
        fun optInt(column: String) = optLong(column)?.toInt()
        fun optDouble(column: String) = optText(column)?.let { double(file, it) }
    }
}

/** Rows by column name: missing required columns fail, extra ones are ignored. */
private fun <T> csvTable(
    name: String,
    bytes: ByteArray,
    columns: List<String>,
    expectedRows: Int?,
    row: ((String) -> String) -> T,
): List<T> {
    val records = Csv.parse(bytes.decodeToString())
    val header = records.firstOrNull() ?: fail("$name has no header row")
    val index = columns.associateWith { column ->
        header.indexOf(column).takeIf { it >= 0 } ?: fail("$name has no $column column")
    }
    val data = records.drop(1)
    ensure(expectedRows == null || expectedRows == data.size) { "$name has the wrong rows" }
    return data.map { record ->
        ensure(record.size >= header.size) { "$name has a short row" }
        row { column -> record[index.getValue(column)] }
    }
}

private fun fail(message: String, cause: Throwable? = null): Nothing = throw ExportFormatException(message, cause)

private inline fun ensure(condition: Boolean, message: () -> String) {
    if (!condition) fail(message())
}

private fun <T> unique(what: String, keys: List<T>): Set<T> {
    val set = HashSet<T>(keys.size * 2)
    keys.forEach { ensure(set.add(it)) { "Duplicate $what: $it" } }
    return set
}

private fun HashMap<String, String>.intern(value: String): String = getOrPut(value) { value }

private fun long(name: String, value: String): Long = value.toLongOrNull() ?: fail("$name: \"$value\" is not a number")

private fun double(name: String, value: String): Double =
    value.toDoubleOrNull()?.takeIf { it.isFinite() } ?: fail("$name: \"$value\" is not a number")

private fun day(name: String, value: String): LocalDate = try {
    LocalDate.parse(value)
} catch (e: DateTimeParseException) {
    fail("$name: \"$value\" is not a day", e)
}

private fun instant(value: String): Instant = try {
    Instant.parse(value)
} catch (e: DateTimeParseException) {
    fail("\"$value\" is not a time", e)
}

/** `#AARRGGBB` → ARGB as an unsigned 32-bit value. */
fun parseArgbColor(text: String): Long {
    ensure(text.length == COLOR_LENGTH && text[0] == '#') { "\"$text\" is not #AARRGGBB" }
    return text.substring(1).toLongOrNull(HEX) ?: fail("\"$text\" is not #AARRGGBB")
}

/** ARGB (the low 32 bits) → `#AARRGGBB`. */
fun formatArgbColor(argb: Long): String = "#%08X".format(java.util.Locale.ROOT, argb and ARGB_MASK)

private const val COLOR_LENGTH = 9
private const val HEX = 16
private const val ARGB_MASK = 0xFFFFFFFFL
