package com.vkoukoutsas.taskmonium.core.portability

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** FIT-16: the fitness files are additive: written only when there is data, read back exactly. */
class FitnessArchiveTest {
    private val walk = ActivitySessionExportRow(
        hcId = "hc-1",
        startMs = 1_000,
        endMs = 61_000,
        zoneOffsetSeconds = 3600,
        endZoneOffsetSeconds = null,
        hcType = 79,
        activity = "walking",
        title = "Evening, \"long\" walk",
        sourcePackage = "com.google.android.apps.fitness",
        recordingMethod = 1,
        activeMs = 60_000,
        lastModifiedMs = 70_000,
        notes = "line one\nline two",
        deviceType = 2,
        hasRoute = true,
        plannedSessionId = null,
        deletedInHcMs = null,
        hiddenAtMs = 80_000,
    )
    private val tables = FitnessTables(
        hours = listOf(FitnessHourRow("steps", 7_200_000, 812.0), FitnessHourRow("steps", 3_600_000, 1_204.5)),
        sessions = listOf(
            walk,
            walk.copy(hcId = "hc-0", startMs = 0, title = null, hasRoute = false, hiddenAtMs = null),
        ),
        values = listOf(ActivityValueRow("hc-1", "steps", 4_321.0)),
    )

    private fun archive(fitness: FitnessTables): ByteArray {
        val out = ByteArrayOutputStream()
        ArchiveWriter(out).use { writer ->
            writer.writeFitness(fitness)
            writer.finish(Samples.manifest)
        }
        return out.toByteArray()
    }

    private fun read(bytes: ByteArray) = ArchiveReader().read(ByteArrayInputStream(bytes))

    @Test
    fun `fitness reads back exactly, sorted by start`() {
        val read = read(archive(tables)).fitness
        assertThat(read.hours.map { it.startMs }).containsExactly(3_600_000L, 7_200_000L).inOrder()
        assertThat(read.hours.first().value).isEqualTo(1_204.5)
        assertThat(read.sessions.map { it.hcId }).containsExactly("hc-0", "hc-1").inOrder()
        assertThat(read.sessions.last()).isEqualTo(walk)
        assertThat(read.values).isEqualTo(tables.values)
    }

    @Test
    fun `no fitness data writes no fitness files`() {
        val manifest = read(archive(FitnessTables())).manifest
        assertThat(manifest.files.keys).containsNoneOf(
            ExportFormat.FITNESS_HOURLY,
            ExportFormat.ACTIVITY_SESSIONS,
            ExportFormat.ACTIVITY_VALUES,
        )
    }

    @Test
    fun `a value of a session that isn't exported is refused`() {
        val orphan = tables.copy(values = listOf(ActivityValueRow("missing", "steps", 1.0)))
        val error = assertThrows(ExportFormatException::class.java) { read(archive(orphan)) }
        assertThat(error.message).contains("isn't exported")
    }
}
