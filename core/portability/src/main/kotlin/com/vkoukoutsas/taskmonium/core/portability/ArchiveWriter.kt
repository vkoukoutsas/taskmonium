package com.vkoukoutsas.taskmonium.core.portability

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import java.io.Closeable
import java.io.FilterOutputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.security.MessageDigest
import java.time.YearMonth
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes an archive (docs/EXPORT_FORMAT.md §2) to [out] as a stream: one month of sessions at a time, so memory stays
 * bounded however long the history is. Each file's SHA-256, size and row count is recorded as it is written, and
 * [finish] writes the manifest last. Closing [out] stays the caller's job.
 *
 * Entries get a fixed timestamp, so the same data always gives the same archive bytes. Free-text CSV columns carry
 * the formula guard of §4.1 ([Csv.guard]); [ArchiveReader] takes it off again.
 */
@Suppress("TooManyFunctions") // one writer per file of the format
class ArchiveWriter(out: OutputStream) : Closeable {
    private val zip = ZipOutputStream(out)
    private val files = linkedMapOf<String, FileEntry>()
    private var finished = false

    /** Sessions written so far, over all months. */
    var sessionRows: Int = 0
        private set

    fun writeApps(apps: List<ExportedApp>) =
        writeJson(ExportFormat.APPS, ListSerializer(ExportedApp.serializer()), apps)

    fun writeCategories(categories: List<ExportedCategory>) =
        writeJson(ExportFormat.CATEGORIES, ListSerializer(ExportedCategory.serializer()), categories)

    fun writeRules(rules: List<ExportedRule>) =
        writeJson(ExportFormat.RULES, ListSerializer(ExportedRule.serializer()), rules)

    /** One month's file. [rows] must all have their day in [month]; they are written sorted by start time. */
    fun writeSessions(month: YearMonth, rows: List<SessionRow>) {
        rows.forEach {
            require(YearMonth.from(it.day) == month) { "Session on ${it.day} written to $month" }
            require(it.endMs > it.startMs) { "Session of ${it.packageName} at ${it.startMs} ends before it starts" }
        }
        val sorted = rows.sortedWith(compareBy({ it.startMs }, { it.deviceId }, { it.packageName }))
        writeCsv(ExportFormat.sessionFile(month), ExportFormat.SESSION_COLUMNS, sorted) {
            listOf(it.deviceId, it.packageName, it.startMs.toString(), it.endMs.toString(), it.day.toString())
        }
        sessionRows += rows.size
    }

    fun writeGoalEntries(rows: List<GoalEntryRow>) {
        val sorted = rows.sortedWith(compareBy({ it.day }, { it.loggedAtMs }, { it.uid }))
        writeCsv(ExportFormat.GOAL_ENTRIES, ExportFormat.GOAL_ENTRY_COLUMNS, sorted) {
            val note = Csv.guard(it.note)
            listOf(it.uid, it.ruleUid, it.day.toString(), it.loggedAtMs.toString(), it.amount.toString(), note)
        }
    }

    /** GOAL-10 results, sorted by goal, unit and window. */
    fun writeRuleResults(rows: List<RuleResultRow>) {
        val sorted = rows.sortedWith(compareBy({ it.ruleUid }, { it.unit }, { it.firstDay }))
        writeCsv(ExportFormat.RULE_RESULTS, ExportFormat.RULE_RESULT_COLUMNS, sorted) {
            listOf(
                it.ruleUid,
                it.unit,
                it.firstDay.toString(),
                it.lastDay.toString(),
                it.status,
                it.amount?.toString(),
                it.target?.toString(),
                it.metByPartUid,
                it.source,
                it.computedAtMs.toString(),
                Csv.guard(it.definition),
            )
        }
    }

    fun writeAchievements(achievements: List<ExportedAchievement>) = writeJson(
        ExportFormat.ACHIEVEMENTS,
        ListSerializer(ExportedAchievement.serializer()),
        achievements.sortedWith(compareBy({ it.earnedDay }, { it.uid })),
    )

    fun writeGoalGroups(groups: List<ExportedGoalGroup>) = writeJson(
        ExportFormat.GOAL_GROUPS,
        ListSerializer(ExportedGoalGroup.serializer()),
        groups.sortedBy { it.uid }.map { it.copy(ruleUids = it.ruleUids.sorted()) },
    )

    /** DNT-09: policies, sorted by package. */
    fun writeUntracked(policies: List<ExportedTrackingPolicy>) = writeJson(
        ExportFormat.UNTRACKED,
        ListSerializer(ExportedTrackingPolicy.serializer()),
        policies.sortedBy { it.packageName },
    )

    /** DNT-09: kept daily totals, sorted by day, device and package. */
    fun writeUntrackedDaily(rows: List<UntrackedDayRow>) {
        val sorted = rows.sortedWith(compareBy({ it.day }, { it.deviceId }, { it.packageName }))
        writeCsv(ExportFormat.UNTRACKED_DAILY, ExportFormat.UNTRACKED_DAILY_COLUMNS, sorted) {
            listOf(it.deviceId, it.packageName, it.day.toString(), it.foregroundMs.toString())
        }
    }

    /** FIT-16: each fitness file that has rows, sorted by their keys. */
    fun writeFitness(tables: FitnessTables) {
        val hours = tables.hours.sortedWith(compareBy({ it.startMs }, { it.metric }))
        if (hours.isNotEmpty()) {
            writeCsv(ExportFormat.FITNESS_HOURLY, ExportFormat.FITNESS_HOURLY_COLUMNS, hours) {
                listOf(it.metric, it.startMs.toString(), it.value.toString())
            }
        }
        val sessions = tables.sessions.sortedWith(compareBy({ it.startMs }, { it.hcId }))
        if (sessions.isNotEmpty()) {
            writeCsv(ExportFormat.ACTIVITY_SESSIONS, ExportFormat.ACTIVITY_SESSION_COLUMNS, sessions) { it.fields() }
        }
        val values = tables.values.sortedWith(compareBy({ it.hcId }, { it.metric }))
        if (values.isNotEmpty()) {
            writeCsv(ExportFormat.ACTIVITY_VALUES, ExportFormat.ACTIVITY_VALUE_COLUMNS, values) {
                listOf(it.hcId, it.metric, it.value.toString())
            }
        }
    }

    private fun ActivitySessionExportRow.fields(): List<String?> = listOf(
        hcId,
        startMs.toString(),
        endMs.toString(),
        zoneOffsetSeconds?.toString(),
        endZoneOffsetSeconds?.toString(),
        hcType.toString(),
        activity,
        Csv.guard(title),
        sourcePackage,
        recordingMethod?.toString(),
        activeMs.toString(),
        lastModifiedMs.toString(),
        Csv.guard(notes),
        deviceType?.toString(),
        if (hasRoute) "1" else "0",
        plannedSessionId,
        deletedInHcMs?.toString(),
        hiddenAtMs?.toString(),
    )

    /** HCD-16: each health file that has rows, sorted by their keys. */
    fun writeHealth(tables: HealthTables) {
        val records = tables.records.sortedWith(compareBy({ it.startMs }, { it.hcId }))
        writeIfAny(ExportFormat.HEALTH_RECORDS, ExportFormat.HEALTH_RECORD_COLUMNS, records) {
            listOf(
                it.hcId, it.recordType, it.startMs.toString(), it.endMs.toString(),
                it.startZoneOffsetSeconds?.toString(), it.endZoneOffsetSeconds?.toString(), it.sourcePackage,
                it.recordingMethod?.toString(), it.deviceType?.toString(), Csv.guard(it.title), Csv.guard(it.notes),
                Csv.guard(it.payload),
                it.lastModifiedMs.toString(), it.deletedInHcMs?.toString(),
            )
        }
        val values = tables.values.sortedWith(compareBy({ it.hcId }, { it.field }))
        writeIfAny(ExportFormat.HEALTH_VALUES, ExportFormat.HEALTH_VALUE_COLUMNS, values) {
            listOf(it.hcId, it.field, it.numValue?.toString(), Csv.guard(it.textValue))
        }
        val sleep = tables.sleep.sortedWith(compareBy({ it.startMs }, { it.hcId }))
        writeIfAny(ExportFormat.SLEEP_SESSIONS, ExportFormat.SLEEP_SESSION_COLUMNS, sleep) {
            listOf(
                it.hcId, it.startMs.toString(), it.endMs.toString(), it.startZoneOffsetSeconds?.toString(),
                it.endZoneOffsetSeconds?.toString(), Csv.guard(it.title), Csv.guard(it.notes), it.sourcePackage,
                it.recordingMethod?.toString(), it.deviceType?.toString(), it.lastModifiedMs.toString(),
                it.deletedInHcMs?.toString(),
            )
        }
        val stages = tables.stages.sortedWith(compareBy({ it.hcId }, { it.startMs }))
        writeIfAny(ExportFormat.SLEEP_STAGES, ExportFormat.SLEEP_STAGE_COLUMNS, stages) {
            listOf(it.hcId, it.startMs.toString(), it.endMs.toString(), it.stage.toString())
        }
    }

    private fun <T> writeIfAny(name: String, header: List<String>, rows: List<T>, fields: (T) -> List<String?>) {
        if (rows.isNotEmpty()) writeCsv(name, header, rows, fields)
    }

    /** Writes the manifest, listing every file written before, and ends the zip. Returns the manifest written. */
    fun finish(manifest: Manifest): Manifest {
        check(!finished) { "Archive already finished" }
        val complete = manifest.copy(files = LinkedHashMap(files))
        entry(ExportFormat.MANIFEST) { stream ->
            stream.write(ExportFormat.json.encodeToString(Manifest.serializer(), complete).toByteArray())
            stream.write('\n'.code)
        }
        files.remove(ExportFormat.MANIFEST)
        zip.finish()
        finished = true
        return complete
    }

    override fun close() {
        // Skip zip.finish() if aborted before finish(manifest), so incomplete exports leave no central directory.
        if (finished) zip.flush()
    }

    private fun <T> writeJson(name: String, serializer: KSerializer<T>, value: T) = entry(name) { stream ->
        stream.write(ExportFormat.json.encodeToString(serializer, value).toByteArray())
        stream.write('\n'.code)
    }

    private fun <T> writeCsv(name: String, header: List<String>, rows: List<T>, fields: (T) -> List<String?>) {
        entry(name, rows = rows.size) { stream ->
            val writer = OutputStreamWriter(stream, Charsets.UTF_8).buffered(BUFFER)
            Csv.writeRow(writer, header)
            rows.forEach { Csv.writeRow(writer, fields(it)) }
            writer.flush()
        }
    }

    private fun entry(name: String, rows: Int? = null, write: (OutputStream) -> Unit) {
        check(!finished) { "Archive already finished" }
        require(name !in files) { "$name written twice" }
        zip.putNextEntry(ZipEntry(name).apply { time = FIXED_TIME })
        val stream = HashingStream(zip)
        write(stream)
        zip.closeEntry()
        files[name] = FileEntry(sha256 = stream.hex(), bytes = stream.count, rows = rows)
    }

    /** Hashes and counts what passes through; never closes the zip. */
    private class HashingStream(out: OutputStream) : FilterOutputStream(out) {
        private val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            digest.update(b.toByte())
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            digest.update(b, off, len)
            count += len
        }

        override fun close() = flush()

        fun hex(): String = digest.digest().toHex()
    }

    private companion object {
        const val BUFFER = 64 * 1024

        /** 2000-01-01 local time, so archives of the same data are byte-identical. */
        val FIXED_TIME = java.time.LocalDateTime.of(2000, 1, 1, 0, 0)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
