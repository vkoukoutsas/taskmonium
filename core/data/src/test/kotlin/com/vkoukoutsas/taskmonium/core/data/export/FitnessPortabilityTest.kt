package com.vkoukoutsas.taskmonium.core.data.export

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HiddenActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.ImportBatch
import org.junit.Test

/** FIT-16: stored rows to export rows and back; only this phone's archive brings fitness back. */
class FitnessPortabilityTest {
    private val session = ActivitySessionEntity(
        hcId = "a",
        startMs = 0,
        endMs = 1_000,
        zoneOffsetSeconds = 3600,
        hcType = 79,
        activity = "walking",
        title = "Walk",
        sourcePackage = "fit",
        recordingMethod = 1,
        activeMs = 1_000,
        lastModifiedMs = 5,
        syncedAtMs = 9,
        notes = "n",
        hasRoute = true,
    )
    private val tables = fitnessTables(
        hours = listOf(FitnessHourEntity("steps", 0, 100.0, 9)),
        sessions = listOf(session, session.copy(hcId = "b")),
        values = listOf(ActivitySessionValueEntity("a", "steps", 12.0)),
        hidden = listOf(HiddenActivitySessionEntity("b", 77)),
    )

    @Test
    fun `round trip keeps every column and the hidden mark`() {
        val batch = ImportBatch().withFitness(tables, fromThisPhone = true, syncedAtMs = 500)

        assertThat(batch.activitySessions).containsExactly(
            session.copy(syncedAtMs = 500),
            session.copy(hcId = "b", syncedAtMs = 500),
        )
        assertThat(batch.fitnessHours).containsExactly(FitnessHourEntity("steps", 0, 100.0, 500))
        assertThat(batch.activityValues).containsExactly(ActivitySessionValueEntity("a", "steps", 12.0))
        assertThat(batch.hiddenActivities).containsExactly(HiddenActivitySessionEntity("b", 77))
    }

    @Test
    fun `another phone's fitness is not imported`() {
        assertThat(ImportBatch().withFitness(tables, fromThisPhone = false, syncedAtMs = 500)).isEqualTo(ImportBatch())
    }

    @Test
    fun `REV-15 fitnessTables excludes soft-deleted sessions and their values`() {
        val deleted = session.copy(hcId = "deleted", deletedInHcMs = 123L)
        val filtered = fitnessTables(
            hours = listOf(FitnessHourEntity("steps", 0, 100.0, 9)),
            sessions = listOf(session, deleted),
            values = listOf(
                ActivitySessionValueEntity("a", "steps", 12.0),
                ActivitySessionValueEntity("deleted", "steps", 99.0),
            ),
            hidden = listOf(HiddenActivitySessionEntity("deleted", 77)),
        )

        assertThat(filtered.sessions.map { it.hcId }).containsExactly("a")
        assertThat(filtered.values.map { it.hcId }).containsExactly("a")
        assertThat(filtered.hours).hasSize(1)
    }
}
