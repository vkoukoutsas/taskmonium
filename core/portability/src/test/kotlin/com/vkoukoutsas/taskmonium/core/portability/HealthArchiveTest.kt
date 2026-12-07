package com.vkoukoutsas.taskmonium.core.portability

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** HCD-16: health records and sleep are additive files, read back exactly. */
class HealthArchiveTest {
    private val weight = HealthRecordExportRow(
        hcId = "w1",
        recordType = "weight",
        startMs = 1_000,
        endMs = 1_000,
        startZoneOffsetSeconds = 3600,
        endZoneOffsetSeconds = null,
        sourcePackage = "scale",
        recordingMethod = 2,
        deviceType = null,
        title = null,
        notes = "after, \"run\"",
        payload = """{"kg":72.5}""",
        lastModifiedMs = 9,
        deletedInHcMs = null,
    )
    private val night = SleepSessionExportRow("s1", 0, 28_800_000, 3600, 3600, "Night", null, "watch", 1, 3, 5, null)
    private val tables = HealthTables(
        records = listOf(weight),
        values = listOf(HealthValueRow("w1", "kg", 72.5, null), HealthValueRow("w1", "note", null, "ok")),
        sleep = listOf(night),
        stages = listOf(SleepStageRow("s1", 3_600_000, 7_200_000, 5), SleepStageRow("s1", 0, 3_600_000, 4)),
    )

    private fun read(health: HealthTables): ExportArchive {
        val out = ByteArrayOutputStream()
        ArchiveWriter(out).use { writer ->
            writer.writeHealth(health)
            writer.finish(Samples.manifest)
        }
        return ArchiveReader().read(ByteArrayInputStream(out.toByteArray()))
    }

    @Test
    fun `health reads back exactly`() {
        val health = read(tables).health
        assertThat(health.records).containsExactly(weight)
        assertThat(health.values).containsExactly(*tables.values.toTypedArray())
        assertThat(health.sleep).containsExactly(night)
        assertThat(health.stages.map { it.startMs }).containsExactly(0L, 3_600_000L).inOrder()
    }

    @Test
    fun `nothing to write writes no files, a stage without its session is refused`() {
        assertThat(read(HealthTables()).manifest.files.keys).doesNotContain(ExportFormat.HEALTH_RECORDS)
        val orphan = tables.copy(sleep = emptyList())
        assertThrows(ExportFormatException::class.java) { read(orphan) }
    }
}
