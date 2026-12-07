package com.vkoukoutsas.taskmonium.core.data.export

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepSessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepStageEntity
import com.vkoukoutsas.taskmonium.core.database.model.ImportBatch
import org.junit.Test

/** HCD-16: stored rows to export rows and back; only this phone's archive brings them back. */
class HealthPortabilityTest {
    private val record = HealthRecordEntity(
        hcId = "w1",
        recordType = "weight",
        startMs = 1,
        endMs = 1,
        startZoneOffsetSeconds = 0,
        endZoneOffsetSeconds = 0,
        sourcePackage = "scale",
        recordingMethod = null,
        deviceType = 1,
        payload = "{}",
        lastModifiedMs = 2,
        syncedAtMs = 3,
    )
    private val sleep = SleepSessionEntity("s1", 0, 10, null, null, "Night", null, "watch", null, null, 4, 5)
    private val tables = healthTables(
        listOf(record),
        listOf(HealthRecordValueEntity("w1", "kg", 70.0)),
        listOf(sleep),
        listOf(SleepStageEntity("s1", 0, 10, 4)),
    )

    @Test
    fun `round trip keeps every column`() {
        val batch = ImportBatch().withHealth(tables, fromThisPhone = true, syncedAtMs = 99)
        assertThat(batch.healthRecords).containsExactly(record.copy(syncedAtMs = 99))
        assertThat(batch.healthValues).containsExactly(HealthRecordValueEntity("w1", "kg", 70.0))
        assertThat(batch.sleepSessions).containsExactly(sleep.copy(syncedAtMs = 99))
        assertThat(batch.sleepStages).containsExactly(SleepStageEntity("s1", 0, 10, 4))
    }

    @Test
    fun `another phone's health data is not imported`() {
        assertThat(ImportBatch().withHealth(tables, fromThisPhone = false, syncedAtMs = 99)).isEqualTo(ImportBatch())
    }
}
