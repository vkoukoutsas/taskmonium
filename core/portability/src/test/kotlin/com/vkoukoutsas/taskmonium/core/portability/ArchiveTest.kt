package com.vkoukoutsas.taskmonium.core.portability

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/** DATA-05: the archive round-trips, matches the golden sample, ignores additions and refuses damage. */
class ArchiveTest {
    private val reader = ArchiveReader()

    private fun read(bytes: ByteArray) = reader.read(ByteArrayInputStream(bytes))

    private fun edited(edit: (MutableMap<String, ByteArray>) -> Unit): ByteArray =
        Samples.zip(Samples.unzip(Samples.archive()).also(edit))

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

    /** The expected archive carries the files map only the writer can compute; take it from what was read. */
    private fun ExportArchive.withFilesOf(read: ExportArchive) =
        copy(manifest = manifest.copy(files = read.manifest.files))

    private companion object {
        /** Relative to the module (Gradle runs tests there). */
        const val SAMPLE_DIR = "../../docs/schemas/v1/sample"
    }
}
