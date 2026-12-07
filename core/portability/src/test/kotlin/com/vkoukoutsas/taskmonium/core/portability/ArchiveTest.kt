package com.vkoukoutsas.taskmonium.core.portability

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDate
import java.time.YearMonth

/** DATA-05: the archive round-trips, matches the golden sample, ignores additions and refuses damage. */
@Suppress("StringShouldBeRawString") // CSV and quoting cases need escapes
class ArchiveTest {
    private val reader = ArchiveReader()

    private fun read(bytes: ByteArray) = reader.read(ByteArrayInputStream(bytes))

    private fun edited(edit: (MutableMap<String, ByteArray>) -> Unit): ByteArray = edited(Samples.archive(), edit)

    private fun edited(archive: ByteArray, edit: (MutableMap<String, ByteArray>) -> Unit): ByteArray =
        Samples.zip(Samples.unzip(archive).also(edit))

    /** An archive with what [write] writes, and the sample manifest. */
    private fun archiveOf(write: (ArchiveWriter) -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        ArchiveWriter(out).use { writer ->
            write(writer)
            writer.finish(Samples.manifest)
        }
        return out.toByteArray()
    }

    private fun editManifest(entries: MutableMap<String, ByteArray>, edit: (Manifest) -> Manifest) {
        val text = entries.getValue(ExportFormat.MANIFEST).decodeToString()
        val manifest = ExportFormat.json.decodeFromString(Manifest.serializer(), text)
        entries[ExportFormat.MANIFEST] =
            ExportFormat.json.encodeToString(Manifest.serializer(), edit(manifest)).toByteArray()
    }

    /** Sets the manifest's row count of [name], leaving its hash and size as they are. */
    private fun setRows(entries: MutableMap<String, ByteArray>, name: String, rows: Int?) =
        editManifest(entries) { it.copy(files = it.files + (name to it.files.getValue(name).copy(rows = rows))) }

    /** Recomputes the hash and size of [name] only, for files [Samples.rehash] can't parse. */
    private fun rehashKeepingRows(entries: MutableMap<String, ByteArray>, name: String) {
        val bytes = entries.getValue(name)
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
        editManifest(entries) {
            val entry = it.files.getValue(name).copy(sha256 = hash, bytes = bytes.size.toLong())
            it.copy(files = it.files + (name to entry))
        }
    }

    /** Replaces the first [old] in file [name], which must contain it. */
    private fun MutableMap<String, ByteArray>.replaceIn(name: String, old: String, new: String) {
        val text = getValue(name).decodeToString()
        check(old in text) { "$old not in $name" }
        this[name] = text.replaceFirst(old, new).toByteArray()
    }

    private fun assertRefused(bytes: ByteArray, reason: String) {
        val e = assertThrows(ExportFormatException::class.java) { read(bytes) }
        assertThat(e).hasMessageThat().contains(reason)
    }

    @Test
    fun `an archive reads back exactly as written`() {
        assertThat(read(Samples.archive())).isEqualTo(Samples.expected().withFilesOf(read(Samples.archive())))
    }

    @Test
    fun `the manifest lists every file with hash size and rows, and is the last entry`() {
        val entries = Samples.unzip(Samples.archive())
        assertThat(entries.keys.last()).isEqualTo(ExportFormat.MANIFEST)
        val manifest = read(Samples.archive()).manifest
        assertThat(manifest.files.keys).containsExactly(
            "apps.json",
            "categories.json",
            "rules.json",
            "sessions/2024-11.csv",
            "sessions/2026-11.csv",
            "sessions/2026-12.csv",
            "goal_entries.csv",
            "rule_results.csv",
            "achievements.json",
            "goal_groups.json",
        ).inOrder()
        assertThat(manifest.files.getValue("sessions/2026-11.csv").rows).isEqualTo(2)
        assertThat(manifest.files.getValue("apps.json").bytes)
            .isEqualTo(entries.getValue("apps.json").size.toLong())
    }

    @Test
    fun `the same data always gives the same bytes`() {
        assertThat(Samples.archive()).isEqualTo(Samples.archive())
    }

    @Test
    fun `quotes commas and line breaks in text survive`() {
        val archive = read(Samples.archive())
        assertThat(archive.goalEntries.last().note).isEqualTo(Samples.NOTE)
        assertThat(archive.categories.last().name).isEqualTo("Work, \"focus\"")
    }

    @Test
    fun `the archive matches the golden sample, and the sample reads back`() {
        val sample = File(SAMPLE_DIR)
        val written = Samples.unzip(Samples.archive())
        if (System.getenv("UPDATE_GOLDEN") == "1") {
            sample.deleteRecursively()
            written.forEach { (name, bytes) -> File(sample, name).apply { parentFile.mkdirs() }.writeBytes(bytes) }
        }
        val golden = sample.walkTopDown().filter { it.isFile }
            .associate { it.relativeTo(sample).invariantSeparatorsPath to it.readBytes() }
        assertThat(golden.keys).containsExactlyElementsIn(written.keys)
        written.forEach { (name, bytes) ->
            assertWithMessage(name).that(String(golden.getValue(name))).isEqualTo(String(bytes))
        }
        // Format section 7: every later version keeps reading the v1 sample.
        val goldenFirst = LinkedHashMap(golden.filterKeys { it != ExportFormat.MANIFEST })
        goldenFirst[ExportFormat.MANIFEST] = golden.getValue(ExportFormat.MANIFEST)
        val fromSample = read(Samples.zip(goldenFirst))
        assertThat(fromSample).isEqualTo(Samples.expected().withFilesOf(fromSample))
    }

    @Test
    fun `unknown fields, columns and files are ignored`() {
        val bytes = edited { entries ->
            entries["apps.json"] = entries.getValue("apps.json").decodeToString()
                .replace(q("'packageName'"), q("'futureField': [1, 2], 'packageName'")).toByteArray()
            val csv = entries.getValue("sessions/2026-11.csv").decodeToString().lines()
                .filter { it.isNotEmpty() }
                .mapIndexed { i, line -> if (i == 0) "$line,utc_offset_s" else "$line,3600" }
            entries["sessions/2026-11.csv"] = (csv.joinToString("\n") + "\n").toByteArray()
            entries["future.json"] = "{\"anything\": true}".toByteArray()
            Samples.rehash(entries, "apps.json", "sessions/2026-11.csv")
            val manifest = entries.remove(ExportFormat.MANIFEST)!!.decodeToString()
                .replaceFirst(q("'format'"), q("'futureTopLevel': {'a': 1}, 'format'"))
            entries[ExportFormat.MANIFEST] = manifest.toByteArray()
        }
        val archive = read(bytes)
        assertThat(archive.apps).isEqualTo(Samples.apps)
        assertThat(archive.sessions).isEqualTo(Samples.expected().sessions)
    }

    @Test
    fun `a newer format version is refused`() {
        val bytes = edited { entries ->
            entries[ExportFormat.MANIFEST] = entries.getValue(ExportFormat.MANIFEST).decodeToString()
                .replace("\"formatVersion\": 1", "\"formatVersion\": 2").toByteArray()
        }
        assertRefused(bytes, "newer Taskmonium")
    }

    @Test
    fun `an encrypted archive is refused`() {
        val bytes = edited { entries ->
            entries[ExportFormat.MANIFEST] = entries.getValue(ExportFormat.MANIFEST).decodeToString()
                .replace(q("'encryption': null"), q("'encryption': {'algorithm': 'AES-GCM'}")).toByteArray()
        }
        assertRefused(bytes, "Encrypted")
    }

    @Test
    fun `a changed file fails its hash`() {
        val bytes = edited { entries ->
            val csv = entries.getValue("sessions/2026-12.csv")
            entries["sessions/2026-12.csv"] = csv.decodeToString().replace("660000", "660001").toByteArray()
        }
        assertRefused(bytes, "damaged")
    }

    @Test
    fun `a listed file that is missing is refused`() {
        assertRefused(edited { it.remove("rules.json") }, "missing")
    }

    @Test
    fun `no manifest means no export`() {
        assertRefused(edited { it.remove(ExportFormat.MANIFEST) }, "No manifest")
    }

    @Test
    fun `garbage is not a zip`() {
        assertRefused("hello".toByteArray(), "No manifest")
    }

    @Test
    fun `a name that escapes the folder is refused`() {
        assertRefused(edited { it["../evil.csv"] = "x".toByteArray() }, "Unsafe")
    }

    @Test
    fun `an archive over the size limit is refused`() {
        val small = ArchiveReader(ArchiveReader.Limits(maxTotalBytes = 1_000))
        val e = assertThrows(ExportFormatException::class.java) {
            small.read(ByteArrayInputStream(Samples.archive()))
        }
        assertThat(e).hasMessageThat().contains("too large")
    }

    @Test
    fun `too many entries are refused`() {
        val few = ArchiveReader(ArchiveReader.Limits(maxEntries = 3))
        val e = assertThrows(ExportFormatException::class.java) { few.read(ByteArrayInputStream(Samples.archive())) }
        assertThat(e).hasMessageThat().contains("Too many")
    }

    @Test
    fun `a duplicate session is refused`() {
        val bytes = edited { entries ->
            val csv = entries.getValue("sessions/2026-12.csv").decodeToString()
            entries["sessions/2026-12.csv"] = (csv + csv.lines()[1] + "\n").toByteArray()
            Samples.rehash(entries, "sessions/2026-12.csv")
        }
        assertRefused(bytes, "Duplicate session")
    }

    @Test
    fun `a session in the wrong month file is refused`() {
        val bytes = edited { entries ->
            entries["sessions/2026-12.csv"] = entries.getValue("sessions/2026-12.csv").decodeToString()
                .replace("2026-12-01", "2026-11-30").toByteArray()
            Samples.rehash(entries, "sessions/2026-12.csv")
        }
        assertRefused(bytes, "a session on 2026-11-30")
    }

    @Test
    fun `a session of an unlisted device is refused`() {
        val bytes = edited { entries ->
            entries["sessions/2026-12.csv"] = entries.getValue("sessions/2026-12.csv").decodeToString()
                .replace(Samples.PHONE, "00000000-0000-4000-8000-000000000000").toByteArray()
            Samples.rehash(entries, "sessions/2026-12.csv")
        }
        assertRefused(bytes, "unlisted device")
    }

    @Test
    fun `the writer refuses a session outside its month or ending before it starts`() {
        ArchiveWriter(ByteArrayOutputStream()).use { writer ->
            val row = SessionRow(Samples.PHONE, "a", 10, 20, LocalDate.of(2026, 11, 30))
            assertThrows(IllegalArgumentException::class.java) {
                writer.writeSessions(YearMonth.of(2026, 12), listOf(row))
            }
            assertThrows(IllegalArgumentException::class.java) {
                writer.writeSessions(YearMonth.of(2026, 11), listOf(row.copy(endMs = 10)))
            }
        }
    }

    @Test
    fun `colors convert both ways`() {
        assertThat(formatArgbColor(0xFF00696BL)).isEqualTo("#FF00696B")
        assertThat(formatArgbColor(-16_750_229L)).isEqualTo("#FF00696B")
        assertThat(parseArgbColor("#FF00696B")).isEqualTo(0xFF00696BL)
        assertThrows(ExportFormatException::class.java) { parseArgbColor("red") }
    }

    // REV-14 (1): bounds.

    @Test
    fun `folder entries count against the entry limit`() {
        assertRefused(edited { entries -> repeat(2_000) { entries["folder$it/"] = ByteArray(0) } }, "Too many")
        val few = ArchiveReader(ArchiveReader.Limits(maxEntries = 5))
        val onlyFolders = Samples.zip((0 until 10).associate { "d$it/" to ByteArray(0) })
        val e = assertThrows(ExportFormatException::class.java) { few.read(ByteArrayInputStream(onlyFolders)) }
        assertThat(e).hasMessageThat().contains("Too many")
    }

    @Test
    fun `a damaged file the manifest doesn't list is ignored`() {
        val bytes = edited { it[ExportFormat.UNTRACKED_DAILY] = "\"x\"y\n".toByteArray() }
        assertThat(read(bytes).untrackedDaily).isEmpty()
    }

    @Test
    fun `the reader reads a good archive after refusing a bad one`() {
        assertRefused(edited { it.remove("rules.json") }, "missing")
        assertThat(read(Samples.archive())).isEqualTo(Samples.expected().withFilesOf(read(Samples.archive())))
    }

    // REV-14 (3): validation gaps.

    @Test
    fun `goal_entries csv must have the row count the manifest gives`() {
        val reason = "goal_entries.csv has the wrong rows"
        assertRefused(edited { setRows(it, ExportFormat.GOAL_ENTRIES, 5) }, reason)
        assertRefused(edited { setRows(it, ExportFormat.GOAL_ENTRIES, null) }, reason)
    }

    @Test
    fun `a goal whose part isn't exported is refused, an exported part reads`() {
        val missing = edited { entries ->
            entries.replaceIn(ExportFormat.RULES, q("'parts': []"), q("'parts': ['missing-goal']"))
            Samples.rehash(entries, ExportFormat.RULES)
        }
        assertRefused(missing, "a part of goal")
        val water = Samples.goalEntries.first().ruleUid
        val exported = edited { entries ->
            entries.replaceIn(ExportFormat.RULES, q("'parts': []"), q("'parts': ['$water']"))
            Samples.rehash(entries, ExportFormat.RULES)
        }
        assertThat(read(exported).rules.first().parts).containsExactly(water)
    }

    @Test
    fun `a goal period that ends before it starts is refused`() {
        val bytes = edited { entries ->
            entries.replaceIn(ExportFormat.RULES, q("'startDay': '2026-11-01'"), q("'startDay': '2026-12-01'"))
            Samples.rehash(entries, ExportFormat.RULES)
        }
        assertRefused(bytes, "ends before it starts")
    }

    @Test
    fun `a sleep stage that ends before it starts is refused`() {
        val health = HealthTables(sleep = listOf(night), stages = listOf(SleepStageRow("s1", 7_200_000, 3_600_000, 4)))
        assertRefused(archiveOf { it.writeHealth(health) }, "A sleep stage ends before it starts")
    }

    @Test
    fun `whole numbers too large for their column are refused, not truncated`() {
        val amount = edited { entries ->
            entries.replaceIn(ExportFormat.GOAL_ENTRIES, ",1764500000000,2,", ",1764500000000,4294967298,")
            Samples.rehash(entries, ExportFormat.GOAL_ENTRIES)
        }
        assertRefused(amount, "out of range")

        val health = archiveOf {
            it.writeHealth(HealthTables(sleep = listOf(night), stages = listOf(SleepStageRow("s1", 0, 3_600_000, 4))))
        }
        // 4294967300 used to wrap to stage 4.
        val stage = edited(health) { entries ->
            entries.replaceIn(ExportFormat.SLEEP_STAGES, "s1,0,3600000,4\n", "s1,0,3600000,4294967300\n")
            Samples.rehash(entries, ExportFormat.SLEEP_STAGES)
        }
        assertRefused(stage, "out of range")

        // 4294967375 used to wrap to exercise type 79.
        val type = edited(archiveOf { it.writeFitness(FitnessTables(sessions = listOf(walk))) }) { entries ->
            entries.replaceIn(ExportFormat.ACTIVITY_SESSIONS, ",79,walking,", ",4294967375,walking,")
            Samples.rehash(entries, ExportFormat.ACTIVITY_SESSIONS)
        }
        assertRefused(type, "out of range")
        val offset = edited(archiveOf { it.writeFitness(FitnessTables(sessions = listOf(walk))) }) { entries ->
            entries.replaceIn(ExportFormat.ACTIVITY_SESSIONS, "hc-1,1000,61000,,", "hc-1,1000,61000,-2147483649,")
            Samples.rehash(entries, ExportFormat.ACTIVITY_SESSIONS)
        }
        assertRefused(offset, "out of range")
    }

    @Test
    fun `text after a closing CSV quote is refused`() {
        listOf("\"a\"b,c\n", "\"a\" ,c\n", "a,\"b\"c\n", "\"a\"\rb\n", "\"a\"\"b\"x\n", "x\n\"a\"b").forEach { text ->
            val e = assertThrows(ExportFormatException::class.java) { Csv.parse(text) }
            assertWithMessage(text).that(e).hasMessageThat().contains("after a closing quote")
        }
        val bytes = edited { entries ->
            entries.replaceIn(ExportFormat.GOAL_ENTRIES, "second line\"\n", "second line\"x\n")
            rehashKeepingRows(entries, ExportFormat.GOAL_ENTRIES)
        }
        assertRefused(bytes, "after a closing quote")
    }

    @Test
    fun `quoted fields end at a comma, a line end or the end of the text`() {
        val records = Csv.parse("\"a\",b\r\n\"c\"\n\"\"\n")
        assertThat(records).isEqualTo(listOf(listOf("a", "b"), listOf("c"), listOf("")))
        assertThat(Csv.parse("\"a\"\"b\"")).isEqualTo(listOf(listOf("a\"b")))
        assertThat(Csv.parse("a,b,")).isEqualTo(listOf(listOf("a", "b", "")))
        assertThat(Csv.parse("a\rb,c\r\n")).isEqualTo(listOf(listOf("a\rb", "c")))
        assertThat(Csv.parse("")).isEmpty()
    }

    // REV-14 (4): CSV formula injection.

    @Test
    fun `the formula guard is undone exactly and leaves other text alone`() {
        val texts = listOf("=1", "+1", "-1", "@a", "\ta", "\ra", "'=1", "''=1", "'", "''", "", "plain", "'plain", "-")
        texts.forEach { assertWithMessage(it).that(Csv.unguard(Csv.guard(it).orEmpty())).isEqualTo(it) }
        assertThat(Csv.guard(null)).isNull()
        assertThat(Csv.guard("plain")).isEqualTo("plain")
        assertThat(Csv.guard("'plain")).isEqualTo("'plain")
        assertThat(Csv.guard("{\"a\":1}")).isEqualTo("{\"a\":1}")
        assertThat(Csv.unguard("'plain")).isEqualTo("'plain")
        assertThat(Csv.unguard("'=1")).isEqualTo("=1")
    }

    @Test
    fun `formula-like notes are guarded in the CSV and read back exactly`() {
        val guarded = listOf(
            "=HYPERLINK(\"http://example.invalid\",\"x\")" to "'=HYPERLINK(\"http://example.invalid\",\"x\")",
            "+1+1" to "'+1+1",
            "-2+3" to "'-2+3",
            "@SUM(A1:A2)" to "'@SUM(A1:A2)",
            "\tleading tab" to "'\tleading tab",
            "\rleading return" to "'\rleading return",
            "'=already quoted" to "''=already quoted",
            "''@two quotes" to "'''@two quotes",
            "-" to "'-",
            "'plain quote" to "'plain quote",
            "plain" to "plain",
            "a=b" to "a=b",
        )
        val water = Samples.goalEntries.first().ruleUid
        val rows = guarded.mapIndexed { i, (note, _) ->
            GoalEntryRow("u$i", water, LocalDate.of(2026, 12, 1), 1_000L + i, 1, note)
        }
        val bytes = archiveOf {
            it.writeCategories(Samples.categories)
            it.writeRules(Samples.rules)
            it.writeGoalEntries(rows)
        }
        val csv = Csv.parse(Samples.unzip(bytes).getValue(ExportFormat.GOAL_ENTRIES).decodeToString())
        val notes = csv.drop(1).map { it[ExportFormat.GOAL_ENTRY_COLUMNS.indexOf("note")] }
        assertThat(notes).isEqualTo(guarded.map { it.second })
        assertThat(notes.filter { it.first() in "=+-@\t\r" }).isEmpty()
        assertThat(read(bytes).goalEntries.map { it.note }).isEqualTo(guarded.map { it.first })
    }

    @Test
    fun `formula-like health and fitness text is guarded and reads back exactly`() {
        val record = HealthRecordExportRow(
            hcId = "w1",
            recordType = "weight",
            startMs = 1_000,
            endMs = 1_000,
            startZoneOffsetSeconds = null,
            endZoneOffsetSeconds = null,
            sourcePackage = "scale",
            recordingMethod = null,
            deviceType = null,
            title = "=1+2",
            notes = "@cmd",
            payload = "-1",
            lastModifiedMs = 9,
            deletedInHcMs = null,
        )
        val health = HealthTables(
            records = listOf(record),
            values = listOf(HealthValueRow("w1", "note", null, "+x")),
            sleep = listOf(night.copy(title = "=y", notes = "\tz")),
        )
        val session = walk.copy(title = "=a", notes = "-b")
        val bytes = archiveOf {
            it.writeHealth(health)
            it.writeFitness(FitnessTables(sessions = listOf(session)))
        }
        val files = Samples.unzip(bytes)
        assertThat(files.getValue(ExportFormat.HEALTH_RECORDS).decodeToString()).contains(",'=1+2,'@cmd,'-1,")
        assertThat(files.getValue(ExportFormat.HEALTH_VALUES).decodeToString()).contains(",'+x\n")
        assertThat(files.getValue(ExportFormat.SLEEP_SESSIONS).decodeToString()).contains(",'=y,'\tz,")
        assertThat(files.getValue(ExportFormat.ACTIVITY_SESSIONS).decodeToString()).contains(",'=a,")
        val archive = read(bytes)
        assertThat(archive.health).isEqualTo(health)
        assertThat(archive.fitness.sessions).containsExactly(session)
    }

    // REV-08: aborted ArchiveWriter cleanup.

    @Test
    fun `closing an aborted writer skips zip finish and leaves no central directory`() {
        val unfinished = ByteArrayOutputStream()
        ArchiveWriter(unfinished).use { writer ->
            writer.writeApps(Samples.apps)
        }
        assertThat(hasEndOfCentralDirectory(unfinished.toByteArray())).isFalse()
        assertRefused(unfinished.toByteArray(), "No manifest")

        val abortedEmpty = ByteArrayOutputStream()
        val thrown = assertThrows(IOException::class.java) {
            ArchiveWriter(abortedEmpty).use {
                throw IOException("disk full")
            }
        }
        assertThat(thrown).hasMessageThat().isEqualTo("disk full")
        assertThat(hasEndOfCentralDirectory(abortedEmpty.toByteArray())).isFalse()

        val finished = archiveOf { it.writeApps(Samples.apps) }
        assertThat(hasEndOfCentralDirectory(finished)).isTrue()
    }

    private fun hasEndOfCentralDirectory(bytes: ByteArray): Boolean {
        val eocd = byteArrayOf(0x50, 0x4b, 0x05, 0x06)
        return (0..bytes.size - eocd.size).any { i ->
            eocd.indices.all { j -> bytes[i + j] == eocd[j] }
        }
    }

    /** The expected archive carries the files map only the writer can compute; take it from what was read. */
    private fun ExportArchive.withFilesOf(read: ExportArchive) =
        copy(manifest = manifest.copy(files = read.manifest.files))

    private companion object {
        /** Relative to the module (Gradle runs tests there). */
        const val SAMPLE_DIR = "../../docs/schemas/v1/sample"

        val night = SleepSessionExportRow("s1", 0, 28_800_000, 3600, 3600, "Night", null, "watch", 1, 3, 5, null)
        val walk = ActivitySessionExportRow(
            hcId = "hc-1",
            startMs = 1_000,
            endMs = 61_000,
            zoneOffsetSeconds = null,
            endZoneOffsetSeconds = null,
            hcType = 79,
            activity = "walking",
            title = null,
            sourcePackage = "fit",
            recordingMethod = null,
            activeMs = 60_000,
            lastModifiedMs = 70_000,
            notes = null,
            deviceType = null,
            hasRoute = false,
            plannedSessionId = null,
            deletedInHcMs = null,
            hiddenAtMs = null,
        )
    }
}
