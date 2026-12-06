package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseLapEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseRoutePointEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseSegmentEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepSessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepStageEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** HCD-01 on Room (Robolectric's SQLite): children are replaced with their parent; deleted records are hidden. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class HealthRecordDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        TaskmoniumDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val dao = db.healthRecordDao()

    @After
    fun tearDown() = db.close()

    @Test
    fun `an updated record's fields are replaced, not merged`() = runTest {
        dao.upsertRecordsWithValues(
            listOf(record("bp", 10)),
            listOf(value("bp", "systolic", 120.0), value("bp", "diastolic", 80.0), value("bp", "position", 1.0)),
        )
        dao.upsertRecordsWithValues(
            listOf(record("bp", 10)),
            listOf(value("bp", "systolic", 125.0), value("bp", "diastolic", 82.0)),
        )
        val values = dao.valuesOf(listOf("bp")).associate { it.field to it.numValue }
        assertThat(values).containsExactly("systolic", 125.0, "diastolic", 82.0)
        assertThat(dao.recordCount("blood_pressure")).isEqualTo(1)
        assertThat(dao.latestRecordStart("blood_pressure")).isEqualTo(10)
    }

    @Test
    fun `records deleted in Health Connect stay stored but are hidden`() = runTest {
        dao.upsertRecordsWithValues(
            listOf(record("kept", 10), record("gone", 20).copy(deletedInHcMs = 99)),
            emptyList(),
        )
        val shown = dao.observeRecords("blood_pressure", 0, 100).first()
        assertThat(shown.map { it.hcId }).containsExactly("kept")
        assertThat(dao.recordCount("blood_pressure")).isEqualTo(2)
    }

    @Test
    fun `a night's stages are replaced with the night`() = runTest {
        dao.upsertSleepWithStages(listOf(night("n", 0, 100)), listOf(stage("n", 0, 1), stage("n", 50, 2)))
        dao.upsertSleepWithStages(listOf(night("n", 0, 120)), listOf(stage("n", 0, 4)))
        assertThat(dao.stagesOf(listOf("n")).map { it.stage }).containsExactly(4)
        assertThat(dao.observeSleepInRange(110, 200).first().single().endMs).isEqualTo(120)
        assertThat(dao.latestSleepEnd()).isEqualTo(120)
    }

    @Test
    fun `exercise details and routes are replaced per session`() = runTest {
        db.fitnessDao().upsertSessions(listOf(session("ride")))
        dao.replaceExerciseDetails(
            listOf("ride"),
            listOf(ExerciseSegmentEntity("ride", 0, 10, 1, 0)),
            listOf(ExerciseLapEntity("ride", 0, 10, 1000.0)),
        )
        dao.replaceExerciseDetails(listOf("ride"), emptyList(), listOf(ExerciseLapEntity("ride", 5, 10, 500.0)))
        dao.replaceRoute("ride", listOf(point("ride", 1), point("ride", 2)))
        dao.replaceRoute("ride", listOf(point("ride", 3)))
        assertThat(dao.segmentsOf("ride")).isEmpty()
        assertThat(dao.lapsOf("ride").single().lengthM).isEqualTo(500.0)
        assertThat(dao.routeOf("ride").map { it.timeMs }).containsExactly(3L)
    }

    /** PROD-12 B: "Delete fitness data" covers every table filled from Health Connect. */
    @Test
    fun `delete all clears every Health Connect table`() = runTest {
        val fitness = db.fitnessDao()
        fitness.upsertHours(listOf(FitnessHourEntity("steps", 0, 10.0, 0)))
        fitness.upsertSessions(listOf(session("ride")))
        dao.replaceExerciseDetails(listOf("ride"), listOf(ExerciseSegmentEntity("ride", 0, 10, 1, 0)), emptyList())
        dao.replaceRoute("ride", listOf(point("ride", 1)))
        dao.upsertRecordsWithValues(listOf(record("bp", 10)), listOf(value("bp", "systolic", 120.0)))
        dao.upsertSleepWithStages(listOf(night("n", 0, 100)), listOf(stage("n", 0, 1)))

        fitness.deleteAll()

        assertThat(fitness.hourCount()).isEqualTo(0)
        assertThat(fitness.sessionCount()).isEqualTo(0)
        assertThat(dao.recordCount("blood_pressure")).isEqualTo(0)
        assertThat(dao.valuesOf(listOf("bp"))).isEmpty()
        assertThat(dao.sleepCount()).isEqualTo(0)
        assertThat(dao.stagesOf(listOf("n"))).isEmpty()
        assertThat(dao.segmentsOf("ride")).isEmpty()
        assertThat(dao.routeOf("ride")).isEmpty()
    }

    private fun record(id: String, start: Long) = HealthRecordEntity(
        hcId = id,
        recordType = "blood_pressure",
        startMs = start,
        endMs = start,
        startZoneOffsetSeconds = 3600,
        endZoneOffsetSeconds = 3600,
        sourcePackage = "com.cuff",
        recordingMethod = null,
        deviceType = null,
        lastModifiedMs = 0,
        syncedAtMs = 0,
    )

    private fun value(id: String, field: String, number: Double) = HealthRecordValueEntity(id, field, number)

    private fun night(id: String, start: Long, end: Long) =
        SleepSessionEntity(id, start, end, 3600, 3600, null, null, "com.ring", null, null, 0, 0)

    private fun stage(id: String, start: Long, stage: Int) = SleepStageEntity(id, start, start + 10, stage)

    private fun session(id: String) =
        ActivitySessionEntity(id, 0, 3_600_000, 3600, 8, "biking", null, "com.watch", null, 3_600_000, 0, 0)

    private fun point(id: String, time: Long) = ExerciseRoutePointEntity(id, time, 52.5, 13.4, null, null, null)
}
