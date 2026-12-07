package com.vkoukoutsas.taskmonium.core.portability

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonNull
import java.io.InputStream
import java.io.InputStreamReader
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * Reads and checks an archive (docs/EXPORT_FORMAT.md §6.1) before anything of it is used:
 *  - bounded: at most [Limits.maxEntries] entries (folders included) and [Limits.maxTotalBytes] unpacked; names that
 *    could escape a folder or repeat are refused;
 *  - the manifest names this format, a version this code knows, and no encryption;
 *  - every file the manifest lists is present with its SHA-256, size and row count; unlisted files are ignored;
 *  - rows are consistent: sessions end after they start, sit in their month's file, name a listed device, and are
 *    unique by (device_id, package_name, start_ms); categories, rules, parts and entries reference what exists.
 * Unknown JSON fields and CSV columns are ignored (§7). Any failure throws [ExportFormatException].
 *
 * The zip is read once, as a stream (REV-14): each entry is hashed and parsed while it is unpacked, and only
 * its rows are kept, never its bytes or text. The manifest comes last, so the hashes, sizes, row counts and
 * any parse error are checked once it has been read, before anything is returned.
 */
@Suppress("TooManyFunctions") // one parser per file of the format
class ArchiveReader(private val limits: Limits = Limits()) {

    data class Limits(val maxEntries: Int = DEFAULT_MAX_ENTRIES, val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES)

    /** Years of history repeat a few hundred package names: one String each, not one per row. */
    private val strings = HashMap<String, String>()

    private val loaders: Map<String, Loader> = mapOf(
        json(ExportFormat.MANIFEST, Manifest.serializer()) { manifest = it },
        json(ExportFormat.APPS, APPS) { apps = it },
        json(ExportFormat.CATEGORIES, CATEGORIES) { categories = it },
        json(ExportFormat.RULES, RULES) { rules = it },
        json(ExportFormat.ACHIEVEMENTS, ACHIEVEMENTS) { achievements = it },
        json(ExportFormat.GOAL_GROUPS, GOAL_GROUPS) { goalGroups = it },
        json(ExportFormat.UNTRACKED, UNTRACKED) { untracked = it },
        csv(ExportFormat.GOAL_ENTRIES, ExportFormat.GOAL_ENTRY_COLUMNS, ::goalEntry) { goalEntries = it },
        csv(ExportFormat.RULE_RESULTS, ExportFormat.RULE_RESULT_COLUMNS, ::ruleResult) { ruleResults = it },
        csv(ExportFormat.UNTRACKED_DAILY, ExportFormat.UNTRACKED_DAILY_COLUMNS, ::untrackedDay) {
            untrackedDaily = it
        },
        csv(ExportFormat.FITNESS_HOURLY, ExportFormat.FITNESS_HOURLY_COLUMNS, ::fitnessHour) {
            fitness = fitness.copy(hours = it)
        },
        csv(ExportFormat.ACTIVITY_SESSIONS, ExportFormat.ACTIVITY_SESSION_COLUMNS, ::activity) {
            fitness = fitness.copy(sessions = it)
        },
        csv(ExportFormat.ACTIVITY_VALUES, ExportFormat.ACTIVITY_VALUE_COLUMNS, ::activityValue) {
            fitness = fitness.copy(values = it)
        },
        csv(ExportFormat.HEALTH_RECORDS, ExportFormat.HEALTH_RECORD_COLUMNS, ::healthRecord) {
            health = health.copy(records = it)
        },
        csv(ExportFormat.HEALTH_VALUES, ExportFormat.HEALTH_VALUE_COLUMNS, ::healthValue) {
            health = health.copy(values = it)
        },
        csv(ExportFormat.SLEEP_SESSIONS, ExportFormat.SLEEP_SESSION_COLUMNS, ::sleep) {
            health = health.copy(sleep = it)
        },
        csv(ExportFormat.SLEEP_STAGES, ExportFormat.SLEEP_STAGE_COLUMNS, ::sleepStage) {
            health = health.copy(stages = it)
        },
    )

    /** Not thread-safe: one reader per archive at a time. */
    fun read(input: InputStream): ExportArchive {
        strings.clear()
        try {
            val contents = unzip(input)
            val manifest = contents.manifest
                ?: fail("No manifest.json: not a Taskmonium export, or an incomplete one")
            checkHeader(manifest)
            manifest.files.forEach { (name, entry) -> verify(name, entry, contents.files[name]) }
            // A file's own fault counts only once the manifest lists it; unlisted files are ignored (§7).
            manifest.files.keys.firstNotNullOfOrNull { contents.files[it]?.error }?.let { throw it }
            val archive = assemble(contents, manifest)
            checkReferences(archive)
            return archive
        } finally {
            strings.clear()
        }
    }

    private fun unzip(input: InputStream): Contents {
        val contents = Contents()
        val names = HashSet<String>()
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    // REV-14: folders count too, so piling up folder entries can't get around the bound.
                    ensure(names.size < limits.maxEntries) { "Too many files in archive" }
                    ensure(isSafe(name)) { "Unsafe file name in archive: $name" }
                    ensure(names.add(name)) { "$name appears twice in the archive" }
                    val stream = EntryStream(zip, contents)
                    if (entry.isDirectory) stream.drain() else load(name, stream, contents)
                }
            }
        } catch (e: ZipException) {
            fail("Not a readable zip file", e)
        }
        return contents
    }

    /** Parses entry [name] while it streams in, then records its hash, size, rows and any error of its own. */
    private fun load(name: String, stream: EntryStream, contents: Contents) {
        val loader = loaders[name] ?: ExportFormat.sessionMonth(name)?.let { month -> sessionLoader(name, month) }
        var rows: Int? = null
        var error: ExportFormatException? = null
        if (loader != null) {
            try {
                rows = loader(stream, contents)
            } catch (e: ExportFormatException) {
                // The manifest and the byte limit fail at once; another file only if the manifest lists it.
                if (name == ExportFormat.MANIFEST || stream.overBudget) throw e
                error = e
            }
        }
        stream.drain()
        contents.files[name] = Loaded(stream.sha256(), stream.bytes, rows, error)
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

    private fun verify(name: String, entry: FileEntry, loaded: Loaded?) {
        loaded ?: fail("$name is listed but missing")
        ensure(loaded.bytes == entry.bytes) { "$name has the wrong size" }
        ensure(loaded.sha256.equals(entry.sha256, ignoreCase = true)) { "$name is damaged (hash)" }
        // Every CSV this reader knows, goal_entries.csv included (REV-14), has the row count the manifest gives.
        loaded.rows?.let { rows -> ensure(entry.rows == rows) { "$name has the wrong rows" } }
    }

    /** The parsed files the manifest lists, in the shape the rest of the app uses. */
    private fun assemble(contents: Contents, manifest: Manifest): ExportArchive {
        fun <T> listed(name: String, rows: List<T>): List<T> = if (name in manifest.files) rows else emptyList()
        val fitness = contents.fitness
        val health = contents.health
        return ExportArchive(
            manifest = manifest,
            apps = listed(ExportFormat.APPS, contents.apps),
            categories = listed(ExportFormat.CATEGORIES, contents.categories),
            rules = listed(ExportFormat.RULES, contents.rules),
            // `sessions/YYYY-MM.csv` sorts by name as by month.
            sessions = contents.sessions.filterKeys { it in manifest.files }.toSortedMap().values.flatten(),
            goalEntries = listed(ExportFormat.GOAL_ENTRIES, contents.goalEntries),
            ruleResults = listed(ExportFormat.RULE_RESULTS, contents.ruleResults),
            achievements = listed(ExportFormat.ACHIEVEMENTS, contents.achievements),
            goalGroups = listed(ExportFormat.GOAL_GROUPS, contents.goalGroups),
            untracked = listed(ExportFormat.UNTRACKED, contents.untracked),
            untrackedDaily = listed(ExportFormat.UNTRACKED_DAILY, contents.untrackedDaily),
            fitness = FitnessTables(
                hours = listed(ExportFormat.FITNESS_HOURLY, fitness.hours),
                sessions = listed(ExportFormat.ACTIVITY_SESSIONS, fitness.sessions),
                values = listed(ExportFormat.ACTIVITY_VALUES, fitness.values),
            ),
            health = HealthTables(
                records = listed(ExportFormat.HEALTH_RECORDS, health.records),
                values = listed(ExportFormat.HEALTH_VALUES, health.values),
                sleep = listed(ExportFormat.SLEEP_SESSIONS, health.sleep),
                stages = listed(ExportFormat.SLEEP_STAGES, health.stages),
            ),
        )
    }

    private fun <T> json(
        name: String,
        serializer: KSerializer<T>,
        store: Contents.(T) -> Unit,
    ): Pair<String, Loader> {
        val loader: Loader = { input, contents ->
            contents.store(decode(name, input, serializer))
            null
        }
        return name to loader
    }

    private fun <T> csv(
        name: String,
        columns: List<String>,
        row: (Fields) -> T,
        store: Contents.(List<T>) -> Unit,
    ): Pair<String, Loader> {
        val loader: Loader = { input, contents ->
            val rows = csvTable(name, input, columns, row)
            contents.store(rows)
            rows.size
        }
        return name to loader
    }

    private fun sessionLoader(name: String, month: YearMonth): Loader = { input, contents ->
        val rows = csvTable(name, input, ExportFormat.SESSION_COLUMNS) { session(it, month) }
        contents.sessions[name] = rows
        rows.size
    }

    private fun <T> decode(name: String, input: InputStream, serializer: KSerializer<T>): T = try {
        ExportFormat.json.decodeFromString(serializer, input.readBytes().decodeToString())
    } catch (e: SerializationException) {
        fail("$name is not valid: ${e.message}", e)
    } catch (e: IllegalArgumentException) {
        fail("$name is not valid: ${e.message}", e)
    }

    /** Rows by column name, mapped as each record streams in: missing columns fail, extra ones are ignored. */
    private fun <T> csvTable(name: String, input: InputStream, columns: List<String>, row: (Fields) -> T): List<T> {
        val rows = ArrayList<T>()
        var fields: Fields? = null
        var width = 0
        Csv.parse(InputStreamReader(input, Charsets.UTF_8)) { record ->
            val current = fields
            if (current == null) {
                val index = columns.associateWith { column ->
                    record.indexOf(column).takeIf { it >= 0 } ?: fail("$name has no $column column")
                }
                fields = Fields(name, index)
                width = record.size
            } else {
                ensure(record.size >= width) { "$name has a short row" }
                current.record = record
                rows.add(row(current))
            }
        }
        ensure(fields != null) { "$name has no header row" }
        return rows
    }

    private fun session(f: Fields, month: YearMonth) = SessionRow(
        deviceId = f.interned("device_id"),
        packageName = f.interned("package_name"),
        startMs = f.long("start_ms"),
        endMs = f.long("end_ms"),
        day = f.day("day"),
    ).also {
        ensure(it.packageName.isNotEmpty()) { "${f.file}: a session has no package name" }
        ensure(it.endMs > it.startMs) { "${f.file}: a session ends before it starts" }
        ensure(YearMonth.from(it.day) == month) { "${f.file}: a session on ${it.day}" }
    }

    private fun goalEntry(f: Fields) = GoalEntryRow(
        uid = f.text("uid"),
        ruleUid = f.text("rule_uid"),
        day = f.day("day"),
        loggedAtMs = f.long("logged_at_ms"),
        amount = f.int("amount"),
        note = f.freeText("note"),
    )

    private fun ruleResult(f: Fields) = RuleResultRow(
        ruleUid = f.interned("rule_uid"),
        unit = f.interned("unit"),
        firstDay = f.day("first_day"),
        lastDay = f.day("last_day"),
        status = f.interned("status"),
        amount = f.optLong("amount"),
        target = f.optLong("target"),
        metByPartUid = f.optText("met_by_part_uid"),
        source = f.interned("source"),
        computedAtMs = f.long("computed_at_ms"),
        definition = Csv.unguard(f.text("definition")),
    ).also { ensure(it.firstDay <= it.lastDay) { "${f.file}: a window ends before it starts" } }

    private fun untrackedDay(f: Fields) = UntrackedDayRow(
        deviceId = f.interned("device_id"),
        packageName = f.interned("package_name"),
        day = f.day("day"),
        foregroundMs = f.long("foreground_ms"),
    ).also { ensure(it.foregroundMs in 0..DAY_MS) { "${f.file}: a day total outside 0..24 h" } }

    private fun fitnessHour(f: Fields) = FitnessHourRow(f.interned("metric"), f.long("start_ms"), f.double("value"))

    private fun activity(f: Fields) = ActivitySessionExportRow(
        hcId = f.id(),
        startMs = f.long("start_ms"),
        endMs = f.long("end_ms"),
        zoneOffsetSeconds = f.optInt("zone_offset_s"),
        endZoneOffsetSeconds = f.optInt("end_zone_offset_s"),
        hcType = f.int("hc_type"),
        activity = f.interned("activity"),
        title = f.freeText("title"),
        sourcePackage = f.interned("source_package"),
        recordingMethod = f.optInt("recording_method"),
        activeMs = f.long("active_ms"),
        lastModifiedMs = f.long("last_modified_ms"),
        notes = f.freeText("notes"),
        deviceType = f.optInt("device_type"),
        hasRoute = f.text("has_route") == "1",
        plannedSessionId = f.optText("planned_session_id"),
        deletedInHcMs = f.optLong("deleted_in_hc_ms"),
        hiddenAtMs = f.optLong("hidden_at_ms"),
    )

    private fun activityValue(f: Fields) = ActivityValueRow(f.text("hc_id"), f.interned("metric"), f.double("value"))

    private fun healthRecord(f: Fields) = HealthRecordExportRow(
        hcId = f.id(),
        recordType = f.interned("record_type"),
        startMs = f.long("start_ms"),
        endMs = f.long("end_ms"),
        startZoneOffsetSeconds = f.optInt("start_zone_offset_s"),
        endZoneOffsetSeconds = f.optInt("end_zone_offset_s"),
        sourcePackage = f.interned("source_package"),
        recordingMethod = f.optInt("recording_method"),
        deviceType = f.optInt("device_type"),
        title = f.freeText("title"),
        notes = f.freeText("notes"),
        payload = f.freeText("payload"),
        lastModifiedMs = f.long("last_modified_ms"),
        deletedInHcMs = f.optLong("deleted_in_hc_ms"),
    )

    private fun healthValue(f: Fields) =
        HealthValueRow(f.text("hc_id"), f.interned("field"), f.optDouble("num_value"), f.freeText("text_value"))

    private fun sleep(f: Fields) = SleepSessionExportRow(
        hcId = f.id(),
        startMs = f.long("start_ms"),
        endMs = f.long("end_ms"),
        startZoneOffsetSeconds = f.optInt("start_zone_offset_s"),
        endZoneOffsetSeconds = f.optInt("end_zone_offset_s"),
        title = f.freeText("title"),
        notes = f.freeText("notes"),
        sourcePackage = f.interned("source_package"),
        recordingMethod = f.optInt("recording_method"),
        deviceType = f.optInt("device_type"),
        lastModifiedMs = f.long("last_modified_ms"),
        deletedInHcMs = f.optLong("deleted_in_hc_ms"),
    )

    private fun sleepStage(f: Fields) =
        SleepStageRow(f.text("hc_id"), f.long("start_ms"), f.long("end_ms"), f.int("stage"))

    private fun checkReferences(archive: ExportArchive) {
        val categoryUids = unique("category", archive.categories.map { it.uid })
        val ruleUids = unique("rule", archive.rules.map { it.uid })
        unique("app", archive.apps.map { it.packageName })
        archive.apps.forEach {
            ensure(it.categoryUid == null || it.categoryUid in categoryUids) {
                "App ${it.packageName} is in a category that isn't exported"
            }
            instant(it.firstSeen)
        }
        archive.categories.forEach { parseArgbColor(it.colorArgb) }
        checkSessions(archive)
        checkRules(archive.rules, categoryUids, ruleUids)
        unique("goal entry", archive.goalEntries.map { it.uid })
        archive.goalEntries.forEach {
            ensure(it.ruleUid in ruleUids) { "A goal entry's goal isn't exported" }
        }
        checkResults(archive, ruleUids)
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
        checkFitness(archive.fitness)
        checkHealth(archive.health)
    }

    private fun checkSessions(archive: ExportArchive) {
        val devices = archive.manifest.devices.mapTo(HashSet()) { it.id }
        archive.sessions.forEach {
            ensure(it.deviceId in devices) { "A session of an unlisted device ${it.deviceId}" }
        }
        unique("session", archive.sessions.map { Triple(it.deviceId, it.packageName, it.startMs) })
    }

    private fun checkRules(rules: List<ExportedRule>, categoryUids: Set<String>, ruleUids: Set<String>) {
        val name = ExportFormat.RULES
        rules.forEach { rule ->
            val uid = rule.target.categoryUid
            ensure(uid == null || uid in categoryUids) { "A rule's category isn't exported" }
            val start = rule.period.startDay?.let { day(name, it) }
            val end = rule.period.endDay?.let { day(name, it) }
            ensure(start == null || end == null || start <= end) { "$name: goal ${rule.uid} ends before it starts" }
            ensure(rule.parts.all { it in ruleUids }) { "$name: a part of goal ${rule.uid} isn't exported" }
            rule.archivedAt?.let { instant(it) }
        }
    }

    /** Results and achievements may name deleted goals (they outlive them); groups name exported goals only. */
    private fun checkResults(archive: ExportArchive, ruleUids: Set<String>) {
        unique("goal result", archive.ruleResults.map { Triple(it.ruleUid, it.unit, it.firstDay) })
        unique("achievement", archive.achievements.map { it.uid })
        archive.achievements.forEach {
            day(ExportFormat.ACHIEVEMENTS, it.earnedDay)
            instant(it.earnedAt)
        }
        unique("goal group", archive.goalGroups.map { it.uid })
        archive.goalGroups.forEach { group ->
            instant(group.createdAt)
            ensure(group.ruleUids.all { it in ruleUids }) {
                "Goal group ${group.name} names a goal that isn't exported"
            }
        }
    }

    /** FIT-16: sessions end after they start, values name an exported session. */
    private fun checkFitness(fitness: FitnessTables) {
        unique("fitness hour", fitness.hours.map { it.metric to it.startMs })
        val ids = unique("activity session", fitness.sessions.map { it.hcId })
        fitness.sessions.forEach {
            ensure(it.endMs >= it.startMs) { "Activity session ${it.hcId} ends before it starts" }
        }
        unique("activity value", fitness.values.map { it.hcId to it.metric })
        fitness.values.forEach {
            ensure(it.hcId in ids) { "${ExportFormat.ACTIVITY_VALUES}: a value of a session that isn't exported" }
        }
    }

    /** HCD-16: values and stages name an exported record or sleep session; nothing ends before it starts. */
    private fun checkHealth(health: HealthTables) {
        val recordIds = unique("health record", health.records.map { it.hcId })
        val sleepIds = unique("sleep session", health.sleep.map { it.hcId })
        unique("health value", health.values.map { it.hcId to it.field })
        unique("sleep stage", health.stages.map { it.hcId to it.startMs })
        ensure(health.values.all { it.hcId in recordIds }) { "A health value's record isn't exported" }
        ensure(health.stages.all { it.hcId in sleepIds }) { "A sleep stage's session isn't exported" }
        ensure(health.records.all { it.endMs >= it.startMs } && health.sleep.all { it.endMs >= it.startMs }) {
            "A health record or sleep session ends before it starts"
        }
        ensure(health.stages.all { it.endMs >= it.startMs }) { "A sleep stage ends before it starts" }
    }

    /** One CSV record at a time, read by column name. */
    private inner class Fields(val file: String, private val index: Map<String, Int>) {
        var record: List<String> = emptyList()

        fun text(column: String): String = record[index.getValue(column)]
        fun id(): String = text("hc_id").also { ensure(it.isNotEmpty()) { "$file: a row has no id" } }
        fun interned(column: String): String = strings.intern(text(column))
        fun optText(column: String): String? = text(column).ifEmpty { null }

        /** A free-text column, with the §4.1 formula guard taken off. */
        fun freeText(column: String): String? = optText(column)?.let(Csv::unguard)
        fun long(column: String): Long = long(file, text(column))
        fun optLong(column: String): Long? = optText(column)?.let { long(file, it) }
        fun int(column: String): Int = int(file, text(column))
        fun optInt(column: String): Int? = optText(column)?.let { int(file, it) }
        fun double(column: String): Double = double(file, text(column))
        fun optDouble(column: String): Double? = optText(column)?.let { double(file, it) }
        fun day(column: String): LocalDate = day(file, text(column))
    }

    /** One zip entry as it is unpacked: hashed and counted, failing as soon as the archive passes the byte limit. */
    private inner class EntryStream(private val zip: ZipInputStream, private val contents: Contents) : InputStream() {
        private val digest = MessageDigest.getInstance("SHA-256")
        var bytes = 0L
            private set
        var overBudget = false
            private set

        override fun read(): Int {
            val b = zip.read()
            if (b >= 0) {
                count(1)
                digest.update(b.toByte())
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = zip.read(b, off, len)
            if (n > 0) {
                count(n)
                digest.update(b, off, n)
            }
            return n
        }

        /** The zip stays open for the next entry. */
        override fun close() = Unit

        /** Reads what the parser left, so the hash and size cover the whole entry. */
        fun drain() {
            val buffer = ByteArray(BUFFER)
            do {
                val n = read(buffer)
            } while (n >= 0)
        }

        fun sha256(): String = digest.digest().toHex()

        private fun count(n: Int) {
            bytes += n
            contents.unpacked += n
            overBudget = contents.unpacked > limits.maxTotalBytes
            ensure(!overBudget) { "Archive is too large to read" }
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

/** Parses one entry from its stream into [Contents]; returns its data rows for a CSV, null otherwise. */
private typealias Loader = (InputStream, Contents) -> Int?

/** What one entry was: its hash and size as unpacked, its rows if a known CSV, and its own parse error if any. */
private class Loaded(val sha256: String, val bytes: Long, val rows: Int?, val error: ExportFormatException?)

/** What one read has parsed so far, by file; only the files the manifest lists are used. */
private class Contents {
    var unpacked = 0L
    var manifest: Manifest? = null
    val files = HashMap<String, Loaded>()
    var apps: List<ExportedApp> = emptyList()
    var categories: List<ExportedCategory> = emptyList()
    var rules: List<ExportedRule> = emptyList()
    val sessions = HashMap<String, List<SessionRow>>()
    var goalEntries: List<GoalEntryRow> = emptyList()
    var ruleResults: List<RuleResultRow> = emptyList()
    var achievements: List<ExportedAchievement> = emptyList()
    var goalGroups: List<ExportedGoalGroup> = emptyList()
    var untracked: List<ExportedTrackingPolicy> = emptyList()
    var untrackedDaily: List<UntrackedDayRow> = emptyList()
    var fitness = FitnessTables()
    var health = HealthTables()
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

/** A whole number that fits an Int: never silently truncated (REV-14). */
private fun int(name: String, value: String): Int {
    val number = long(name, value)
    ensure(number in Int.MIN_VALUE..Int.MAX_VALUE) { "$name: $number is out of range" }
    return number.toInt()
}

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
