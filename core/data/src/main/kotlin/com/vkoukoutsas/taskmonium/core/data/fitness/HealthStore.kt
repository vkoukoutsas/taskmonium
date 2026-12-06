package com.vkoukoutsas.taskmonium.core.data.fitness

import com.vkoukoutsas.taskmonium.core.database.dao.FitnessDao
import com.vkoukoutsas.taskmonium.core.database.dao.HealthRecordDao
import com.vkoukoutsas.taskmonium.core.database.dao.SensitiveRecordDao
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseLapEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseRoutePointEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseSegmentEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepSessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepStageEntity
import javax.inject.Inject

/** One exercise session's rows: the session, its values, segments and laps, and its route when it was readable. */
data class ExerciseRows(
    val session: ActivitySessionEntity,
    val values: List<ActivitySessionValueEntity>,
    val segments: List<ExerciseSegmentEntity>,
    val laps: List<ExerciseLapEntity>,
    /** Null: no readable route, so a stored one is kept. */
    val route: List<ExerciseRoutePointEntity>?,
)

/**
 * Everything [HealthConnectSync] and its importers write: the Health Connect tables of both databases
 * (`taskmonium.db`, `health_sensitive.db`). Writes only add or update; deletions in Health Connect are marks (H5).
 */
@Suppress("TooManyFunctions") // one pair per storage shape, plus deletions
interface HealthStore {
    suspend fun latestHourStart(metric: String): Long?
    suspend fun upsertHours(hours: List<FitnessHourEntity>)

    suspend fun latestSessionEnd(): Long?
    suspend fun upsertExercise(rows: List<ExerciseRows>)

    suspend fun latestSleepEnd(): Long?
    suspend fun upsertSleep(sessions: List<SleepSessionEntity>, stages: List<SleepStageEntity>)

    suspend fun latestRecordStart(recordType: String): Long?
    suspend fun upsertRecords(records: List<HealthRecordEntity>, values: List<HealthRecordValueEntity>)

    suspend fun latestSensitiveStart(recordType: String): Long?
    suspend fun upsertSensitive(records: List<SensitiveRecordEntity>, values: List<SensitiveRecordValueEntity>)

    /** HCD-13: marks every stored row with one of [ids] as deleted in Health Connect. The number marked. */
    suspend fun markDeleted(ids: Set<String>, atMs: Long): Int

    /** PROD-12 B: Delete fitness data, both databases. */
    suspend fun deleteAll()
}

@Suppress("TooManyFunctions") // implements HealthStore
internal class RoomHealthStore @Inject constructor(
    private val fitness: FitnessDao,
    private val records: HealthRecordDao,
    private val sensitive: SensitiveRecordDao,
) : HealthStore {
    override suspend fun latestHourStart(metric: String) = fitness.latestHourStart(metric)

    override suspend fun upsertHours(hours: List<FitnessHourEntity>) = fitness.upsertHours(hours)

    override suspend fun latestSessionEnd() = fitness.latestSessionEnd()

    override suspend fun upsertExercise(rows: List<ExerciseRows>) = records.upsertExercise(
        sessions = rows.map { it.session },
        values = rows.flatMap { it.values },
        segments = rows.flatMap { it.segments },
        laps = rows.flatMap { it.laps },
        routes = rows.mapNotNull { row -> row.route?.let { row.session.hcId to it } }.toMap(),
    )

    override suspend fun latestSleepEnd() = records.latestSleepEnd()

    override suspend fun upsertSleep(sessions: List<SleepSessionEntity>, stages: List<SleepStageEntity>) =
        records.upsertSleepWithStages(sessions, stages)

    override suspend fun latestRecordStart(recordType: String) = records.latestRecordStart(recordType)

    override suspend fun upsertRecords(records: List<HealthRecordEntity>, values: List<HealthRecordValueEntity>) =
        this.records.upsertRecordsWithValues(records, values)

    override suspend fun latestSensitiveStart(recordType: String) = sensitive.latestRecordStart(recordType)

    override suspend fun upsertSensitive(
        records: List<SensitiveRecordEntity>,
        values: List<SensitiveRecordValueEntity>,
    ) = sensitive.upsertRecordsWithValues(records, values)

    override suspend fun markDeleted(ids: Set<String>, atMs: Long): Int =
        if (ids.isEmpty()) 0 else records.markDeleted(ids, atMs) + sensitive.markDeleted(ids, atMs)

    override suspend fun deleteAll() {
        fitness.deleteAll()
        sensitive.deleteAll()
    }
}
