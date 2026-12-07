package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordValueEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** HCD-09: the separate `health_sensitive.db` (schema v1) on Room (Robolectric's SQLite). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class SensitiveRecordDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        SensitiveHealthDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val dao = db.sensitiveRecordDao()

    @After
    fun tearDown() = db.close()

    @Test
    fun `the file name is the one the backup rules exclude`() {
        assertThat(SensitiveHealthDatabase.NAME).isEqualTo("health_sensitive.db")
    }

    @Test
    fun `fields are replaced with their record, deletions are marked and hidden`() = runTest {
        dao.upsertRecordsWithValues(listOf(record("f", 10)), listOf(SensitiveRecordValueEntity("f", "flow", 2.0)))
        dao.upsertRecordsWithValues(listOf(record("f", 10)), listOf(SensitiveRecordValueEntity("f", "flow", 3.0)))
        assertThat(dao.valuesOf(listOf("f")).single().numValue).isEqualTo(3.0)
        assertThat(dao.latestRecordStart("menstruation_flow")).isEqualTo(10)

        assertThat(dao.markDeleted(setOf("f", "other"), atMs = 5)).isEqualTo(1)
        assertThat(dao.observeRecords("menstruation_flow", 0, 100).first()).isEmpty()
        assertThat(dao.recordCount("menstruation_flow")).isEqualTo(1)

        dao.upsertRecordsWithValues(listOf(record("f", 10)), emptyList()) // restored in Health Connect
        assertThat(dao.observeRecords("menstruation_flow", 0, 100).first()).hasSize(1)
    }

    @Test
    fun `delete all empties the database`() = runTest {
        dao.upsertRecordsWithValues(listOf(record("f", 10)), listOf(SensitiveRecordValueEntity("f", "flow", 2.0)))
        dao.deleteAll()
        assertThat(dao.recordCount("menstruation_flow")).isEqualTo(0)
        assertThat(dao.valuesOf(listOf("f"))).isEmpty()
    }

    @Test
    fun `REV-18 valuesOf chunks past 1000 ids without SQLite bind overflow`() = runTest {
        val count = 1_205
        val ids = (0 until count).map { "sr-$it" }
        dao.upsertRecordsWithValues(
            ids.mapIndexed { i, id -> record(id, i.toLong()) },
            ids.mapIndexed { i, id -> SensitiveRecordValueEntity(id, "flow", i.toDouble()) },
        )
        val fetched = dao.valuesOf(ids + ids.first())
        assertThat(fetched).hasSize(count)
        assertThat(fetched.map { it.recordId }.toSet()).containsExactlyElementsIn(ids)
    }

    private fun record(id: String, start: Long) = SensitiveRecordEntity(
        hcId = id,
        recordType = "menstruation_flow",
        startMs = start,
        endMs = start,
        startZoneOffsetSeconds = 3600,
        endZoneOffsetSeconds = 3600,
        sourcePackage = "com.cycle",
        recordingMethod = null,
        deviceType = null,
        lastModifiedMs = 0,
        syncedAtMs = 0,
    )
}
