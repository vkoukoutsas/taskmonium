package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseLapEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseRoutePointEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseSegmentEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepSessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepStageEntity
import kotlinx.coroutines.flow.Flow

/** SQLite's bound-parameter limit is 999 on older versions: id lists are split into chunks of this size. */
private const val ID_CHUNK = 500

/**
 * HCD-01: the schema-v7 Health Connect tables (records with values, sleep, exercise details). Like [FitnessDao] the
 * sync only adds or updates; children of an updated parent are replaced as a whole, so a field or stage that
 * disappeared in Health Connect doesn't linger. Everything here is deleted only by "Delete fitness data"
 * ([FitnessDao.deleteAll]). Ranges are half-open `[fromMs, toMs)` in UTC millis; records deleted in Health Connect
 * (`deleted_in_hc_ms`) are left out of every read.
 */
@Suppress("TooManyFunctions") // records, values, sleep and three kinds of exercise details
@Dao
interface HealthRecordDao {
    /** HCD-12: shown records per type and shown nights, for Settings' counts. */
    @Query(
        "SELECT record_type AS `key`, COUNT(*) AS count FROM health_records WHERE deleted_in_hc_ms IS NULL " +
            "GROUP BY record_type",
    )
    fun observeRecordCounts(): Flow<List<KeyCount>>

    @Query("SELECT COUNT(*) FROM sleep_sessions WHERE deleted_in_hc_ms IS NULL")
    fun observeSleepCount(): Flow<Int>
    // --- Records with values (shape B) ---------------------------------------------------------------------------

    @Upsert
    suspend fun upsertRecords(records: List<HealthRecordEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecordValues(values: List<HealthRecordValueEntity>)

    @Query("DELETE FROM health_record_values WHERE record_id IN (:recordIds)")
    suspend fun deleteRecordValues(recordIds: List<String>)

    /** Records and their fields in one transaction; an updated record's fields are replaced by [values]. */
    @Transaction
    suspend fun upsertRecordsWithValues(records: List<HealthRecordEntity>, values: List<HealthRecordValueEntity>) {
        if (records.isEmpty()) return
        upsertRecords(records)
        records.map { it.hcId }.chunked(ID_CHUNK).forEach { deleteRecordValues(it) }
        values.chunked(ID_CHUNK).forEach { insertRecordValues(it) }
    }

    /** Records of [recordType] starting in `[fromMs, toMs)`, oldest first. */
    @Query(
        """
        SELECT * FROM health_records
        WHERE record_type = :recordType AND start_ms >= :fromMs AND start_ms < :toMs AND deleted_in_hc_ms IS NULL
        ORDER BY start_ms
        """,
    )
    fun observeRecords(recordType: String, fromMs: Long, toMs: Long): Flow<List<HealthRecordEntity>>

    @Query("SELECT * FROM health_record_values WHERE record_id IN (:recordIds)")
    suspend fun valuesOfChunk(recordIds: List<String>): List<HealthRecordValueEntity>

    suspend fun valuesOf(recordIds: List<String>): List<HealthRecordValueEntity> =
        recordIds.distinct().chunked(ID_CHUNK).flatMap { valuesOfChunk(it) }

    /** Start of the newest record of [recordType], for the catch-up window; null when none is stored. */
    @Query("SELECT MAX(start_ms) FROM health_records WHERE record_type = :recordType")
    suspend fun latestRecordStart(recordType: String): Long?

    @Query("SELECT COUNT(*) FROM health_records WHERE record_type = :recordType")
    suspend fun recordCount(recordType: String): Int

    @Query("UPDATE health_records SET deleted_in_hc_ms = :atMs WHERE hc_id IN (:ids) AND deleted_in_hc_ms IS NULL")
    suspend fun markRecordsDeletedChunk(ids: List<String>, atMs: Long): Int

    @Query("UPDATE sleep_sessions SET deleted_in_hc_ms = :atMs WHERE hc_id IN (:ids) AND deleted_in_hc_ms IS NULL")
    suspend fun markSleepDeletedChunk(ids: List<String>, atMs: Long): Int

    @Query("UPDATE activity_sessions SET deleted_in_hc_ms = :atMs WHERE hc_id IN (:ids) AND deleted_in_hc_ms IS NULL")
    suspend fun markSessionsDeletedChunk(ids: List<String>, atMs: Long): Int

    /**
     * H5 / HCD-13: exercise sessions, records and nights deleted in Health Connect get `deleted_in_hc_ms` and are
     * hidden; the rows stay. An upsert of the same id (restored in Health Connect) clears the mark. The number of rows
     * marked.
     */
    @Transaction
    suspend fun markDeleted(ids: Collection<String>, atMs: Long): Int = ids.toList().chunked(ID_CHUNK).sumOf {
        markSessionsDeletedChunk(it, atMs) + markRecordsDeletedChunk(it, atMs) + markSleepDeletedChunk(it, atMs)
    }

    // --- Sleep (shape E) --------------------------------------------------------------------------------------------

    @Upsert
    suspend fun upsertSleepSessions(sessions: List<SleepSessionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSleepStages(stages: List<SleepStageEntity>)

    @Query("DELETE FROM sleep_stages WHERE session_id IN (:sessionIds)")
    suspend fun deleteSleepStages(sessionIds: List<String>)

    /** Nights and their stages in one transaction; an updated night's stages are replaced by [stages]. */
    @Transaction
    suspend fun upsertSleepWithStages(sessions: List<SleepSessionEntity>, stages: List<SleepStageEntity>) {
        if (sessions.isEmpty()) return
        upsertSleepSessions(sessions)
        sessions.map { it.hcId }.chunked(ID_CHUNK).forEach { deleteSleepStages(it) }
        stages.chunked(ID_CHUNK).forEach { insertSleepStages(it) }
    }

    /** Sleep sessions overlapping `[fromMs, toMs)`, oldest first. */
    @Query(
        """
        SELECT * FROM sleep_sessions
        WHERE end_ms > :fromMs AND start_ms < :toMs AND deleted_in_hc_ms IS NULL
        ORDER BY start_ms
        """,
    )
    fun observeSleepInRange(fromMs: Long, toMs: Long): Flow<List<SleepSessionEntity>>

    @Query("SELECT * FROM sleep_stages WHERE session_id IN (:sessionIds) ORDER BY session_id, start_ms")
    suspend fun stagesOfChunk(sessionIds: List<String>): List<SleepStageEntity>

    suspend fun stagesOf(sessionIds: List<String>): List<SleepStageEntity> = sessionIds.distinct()
        .chunked(ID_CHUNK)
        .flatMap { stagesOfChunk(it) }
        .sortedWith(compareBy({ it.sessionId }, { it.startMs }))

    @Query("SELECT MAX(end_ms) FROM sleep_sessions")
    suspend fun latestSleepEnd(): Long?

    /** HCD-16: everything an export holds. */
    @Query("SELECT * FROM health_records")
    suspend fun allRecords(): List<HealthRecordEntity>

    @Query("SELECT * FROM health_record_values")
    suspend fun allValues(): List<HealthRecordValueEntity>

    @Query("SELECT * FROM sleep_sessions")
    suspend fun allSleep(): List<SleepSessionEntity>

    @Query("SELECT * FROM sleep_stages")
    suspend fun allStages(): List<SleepStageEntity>

    @Query("SELECT COUNT(*) FROM sleep_sessions")
    suspend fun sleepCount(): Int

    // --- Exercise details (shape D) ---------------------------------------------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSegments(segments: List<ExerciseSegmentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLaps(laps: List<ExerciseLapEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoutePoints(points: List<ExerciseRoutePointEntity>)

    @Query("DELETE FROM exercise_segments WHERE session_id IN (:sessionIds)")
    suspend fun deleteSegments(sessionIds: List<String>)

    @Query("DELETE FROM exercise_laps WHERE session_id IN (:sessionIds)")
    suspend fun deleteLaps(sessionIds: List<String>)

    @Query("DELETE FROM exercise_route_points WHERE session_id IN (:sessionIds)")
    suspend fun deleteRoutePoints(sessionIds: List<String>)

    /**
     * Replaces the segments and laps of [sessionIds] (which must already be stored in `activity_sessions`) with the
     * given ones, in one transaction.
     */
    @Transaction
    suspend fun replaceExerciseDetails(
        sessionIds: List<String>,
        segments: List<ExerciseSegmentEntity>,
        laps: List<ExerciseLapEntity>,
    ) {
        sessionIds.chunked(ID_CHUNK).forEach {
            deleteSegments(it)
            deleteLaps(it)
        }
        segments.chunked(ID_CHUNK).forEach { insertSegments(it) }
        laps.chunked(ID_CHUNK).forEach { insertLaps(it) }
    }

    @Upsert
    suspend fun upsertExerciseSessions(sessions: List<ActivitySessionEntity>)

    @Upsert
    suspend fun upsertExerciseValues(values: List<ActivitySessionValueEntity>)

    @Query("DELETE FROM activity_session_values WHERE session_id IN (:sessionIds)")
    suspend fun deleteExerciseValues(sessionIds: List<String>)

    /**
     * HCD-07/10: sessions with their values, segments and laps (replaced as a whole) and, for sessions in [routes],
     * their route, in one transaction. A session not in [routes] keeps the route already stored.
     */
    @Transaction
    suspend fun upsertExercise(
        sessions: List<ActivitySessionEntity>,
        values: List<ActivitySessionValueEntity>,
        segments: List<ExerciseSegmentEntity>,
        laps: List<ExerciseLapEntity>,
        routes: Map<String, List<ExerciseRoutePointEntity>>,
    ) {
        if (sessions.isEmpty()) return
        upsertExerciseSessions(sessions)
        val ids = sessions.map { it.hcId }
        ids.chunked(ID_CHUNK).forEach { deleteExerciseValues(it) }
        values.chunked(ID_CHUNK).forEach { upsertExerciseValues(it) }
        replaceExerciseDetails(ids, segments, laps)
        routes.forEach { (id, points) -> replaceRoute(id, points) }
    }

    /** Replaces the route of [sessionId] (stored in `activity_sessions`) with [points]. */
    @Transaction
    suspend fun replaceRoute(sessionId: String, points: List<ExerciseRoutePointEntity>) {
        deleteRoutePoints(listOf(sessionId))
        points.chunked(ID_CHUNK).forEach { insertRoutePoints(it) }
    }

    @Query("SELECT * FROM exercise_segments WHERE session_id = :sessionId ORDER BY start_ms")
    suspend fun segmentsOf(sessionId: String): List<ExerciseSegmentEntity>

    @Query("SELECT * FROM exercise_laps WHERE session_id = :sessionId ORDER BY start_ms")
    suspend fun lapsOf(sessionId: String): List<ExerciseLapEntity>

    @Query("SELECT * FROM exercise_route_points WHERE session_id = :sessionId ORDER BY time_ms")
    suspend fun routeOf(sessionId: String): List<ExerciseRoutePointEntity>
}
