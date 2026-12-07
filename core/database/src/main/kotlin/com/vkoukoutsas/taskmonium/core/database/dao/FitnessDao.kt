package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HiddenActivitySessionEntity
import kotlinx.coroutines.flow.Flow

/** A key (metric or record type) and its row count (HCD-12). */
data class KeyCount(val key: String, val count: Int)

/** A session with its steps (from `activity_session_values`, null = none recorded). */
data class ActivitySessionRow(@Embedded val session: ActivitySessionEntity, val steps: Double?)

/**
 * FIT-03: fitness data copied from Health Connect. Sync only adds or updates (imported data is kept); the one delete is
 * the user's own "Delete fitness data" (PROD-12 B, [deleteAll]).
 */
@Suppress("TooManyFunctions") // hours, sessions, values and their bounds
@Dao
interface FitnessDao {
    /** HCD-12: hours stored per metric key, for Settings' counts. */
    @Query("SELECT metric AS `key`, COUNT(*) AS count FROM fitness_hourly GROUP BY metric")
    fun observeHourCounts(): Flow<List<KeyCount>>

    @Query("SELECT COUNT(*) FROM activity_sessions WHERE deleted_in_hc_ms IS NULL")
    fun observeSessionCount(): Flow<Int>

    @Upsert
    suspend fun upsertHours(hours: List<FitnessHourEntity>)

    /** Hours of [metric] starting in `[fromMs, toMs)`, oldest first. */
    @Query(
        "SELECT * FROM fitness_hourly WHERE metric = :metric AND start_ms >= :fromMs AND start_ms < :toMs " +
            "ORDER BY start_ms",
    )
    fun observeHours(metric: String, fromMs: Long, toMs: Long): Flow<List<FitnessHourEntity>>

    /**
     * Start of the newest hour of any metric. ARCH-15: the key is (metric, start_ms), so the metrics are walked one by
     * one on it (a few index lookups) instead of scanning every hour.
     */
    @Query(
        """
        WITH RECURSIVE m(metric) AS (
            SELECT MIN(metric) FROM fitness_hourly
            UNION ALL
            SELECT (SELECT MIN(h.metric) FROM fitness_hourly h WHERE h.metric > m.metric) FROM m
            WHERE m.metric IS NOT NULL
        )
        SELECT MAX((SELECT MAX(h.start_ms) FROM fitness_hourly h WHERE h.metric = m.metric)) FROM m
        WHERE m.metric IS NOT NULL
        """,
    )
    suspend fun latestHourStart(): Long?

    /** Start of the newest hour of [metric] (on the primary key); null when none is stored. HCD-03 catch-up. */
    @Query("SELECT MAX(start_ms) FROM fitness_hourly WHERE metric = :metric")
    suspend fun latestHourStart(metric: String): Long?

    /**
     * Start of the oldest hour of any metric. REV-18: walks distinct metrics via the `(metric, start_ms)` primary key
     * (a few index lookups) instead of scanning every hour.
     */
    @Query(
        """
        WITH RECURSIVE m(metric) AS (
            SELECT MIN(metric) FROM fitness_hourly
            UNION ALL
            SELECT (SELECT MIN(h.metric) FROM fitness_hourly h WHERE h.metric > m.metric) FROM m
            WHERE m.metric IS NOT NULL
        )
        SELECT MIN((SELECT MIN(h.start_ms) FROM fitness_hourly h WHERE h.metric = m.metric)) FROM m
        WHERE m.metric IS NOT NULL
        """,
    )
    fun observeEarliestHourStart(): Flow<Long?>

    @Upsert
    suspend fun upsertSessions(sessions: List<ActivitySessionEntity>)

    @Upsert
    suspend fun upsertSessionValues(values: List<ActivitySessionValueEntity>)

    /**
     * Sessions and their values in one transaction, so a session never appears without its steps. The sync writes
     * through [HealthRecordDao.upsertExercise] (HCD-07), which also replaces values, segments and laps.
     */
    @Transaction
    suspend fun upsertSessionsWithValues(
        sessions: List<ActivitySessionEntity>,
        values: List<ActivitySessionValueEntity>,
    ) {
        upsertSessions(sessions)
        upsertSessionValues(values)
    }

    /**
     * PROD-12 B: Settings › Fitness › Delete fitness data. Every table filled from Health Connect (hours, sessions,
     * values, segments, laps, routes; records and values; sleep and stages, HCD-01; hidden-session markers, FIT-19),
     * in one transaction, followed by a WAL checkpoint (REV-15). Children go first, so this doesn't depend on
     * foreign-key cascades. Usage history, goals and custom goal entries are other tables and stay.
     */
    suspend fun deleteAll() {
        deleteAllRows()
        checkpointLog()
    }

    @Transaction
    suspend fun deleteAllRows() {
        deleteSessionValues()
        deleteSessionDetails()
        deleteHiddenSessions()
        deleteSessions()
        deleteHours()
        deleteHealthRecords()
        deleteSleep()
    }

    @RawQuery
    suspend fun pragma(query: SupportSQLiteQuery): Int

    /**
     * DNT-05 / REV-15: copy the write-ahead log into the database file and truncate it, so erased fitness rows do not
     * linger in the log (secure_delete overwrites them in the file). Returns 1 when a reader kept it busy.
     */
    suspend fun checkpointLog(): Int = pragma(SimpleSQLiteQuery("PRAGMA wal_checkpoint(TRUNCATE)"))

    /** The schema-v7 children of sessions: segments, laps, route points. */
    suspend fun deleteSessionDetails() {
        deleteExerciseSegments()
        deleteExerciseLaps()
        deleteExerciseRoutePoints()
    }

    suspend fun deleteHealthRecords() {
        deleteHealthRecordValues()
        deleteHealthRecordRows()
    }

    suspend fun deleteSleep() {
        deleteSleepStages()
        deleteSleepSessions()
    }

    @Query("DELETE FROM exercise_segments")
    suspend fun deleteExerciseSegments()

    @Query("DELETE FROM exercise_laps")
    suspend fun deleteExerciseLaps()

    @Query("DELETE FROM exercise_route_points")
    suspend fun deleteExerciseRoutePoints()

    @Query("DELETE FROM health_record_values")
    suspend fun deleteHealthRecordValues()

    @Query("DELETE FROM health_records")
    suspend fun deleteHealthRecordRows()

    @Query("DELETE FROM sleep_stages")
    suspend fun deleteSleepStages()

    @Query("DELETE FROM sleep_sessions")
    suspend fun deleteSleepSessions()

    @Query("DELETE FROM activity_session_values")
    suspend fun deleteSessionValues()

    @Query("DELETE FROM hidden_activity_sessions")
    suspend fun deleteHiddenSessions()

    @Query("DELETE FROM activity_sessions")
    suspend fun deleteSessions()

    @Query("DELETE FROM fitness_hourly")
    suspend fun deleteHours()

    /**
     * Sessions overlapping `[fromMs, toMs)`, oldest first, with their steps. Sessions deleted in Health Connect
     * (`deleted_in_hc_ms`, H5 / HCD-13, marked by [HealthRecordDao.markDeleted]) are left out here and below.
     */
    @Query(
        """
        SELECT s.*, (SELECT v.value FROM activity_session_values v
                     WHERE v.session_id = s.hc_id AND v.metric = 'steps') AS steps
        FROM activity_sessions s
        WHERE s.end_ms > :fromMs AND s.start_ms < :toMs AND s.deleted_in_hc_ms IS NULL
          AND s.hc_id NOT IN (SELECT hc_id FROM hidden_activity_sessions)
        ORDER BY s.start_ms
        """,
    )
    fun observeSessionsInRange(fromMs: Long, toMs: Long): Flow<List<ActivitySessionRow>>

    @Query(
        """
        SELECT s.*, (SELECT v.value FROM activity_session_values v
                     WHERE v.session_id = s.hc_id AND v.metric = 'steps') AS steps
        FROM activity_sessions s WHERE s.hc_id = :hcId AND s.deleted_in_hc_ms IS NULL
        """,
    )
    fun observeSession(hcId: String): Flow<ActivitySessionRow?>

    /** FIT-19: sessions the user hid, newest first (still in Health Connect's import, left out of every total). */
    @Query(
        """
        SELECT s.*, (SELECT v.value FROM activity_session_values v
                     WHERE v.session_id = s.hc_id AND v.metric = 'steps') AS steps
        FROM activity_sessions s JOIN hidden_activity_sessions h ON h.hc_id = s.hc_id
        WHERE s.deleted_in_hc_ms IS NULL
        ORDER BY s.start_ms DESC
        """,
    )
    fun observeHiddenSessions(): Flow<List<ActivitySessionRow>>

    @Query("SELECT EXISTS(SELECT 1 FROM hidden_activity_sessions WHERE hc_id = :hcId)")
    fun observeIsHidden(hcId: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun hide(row: HiddenActivitySessionEntity)

    @Query("DELETE FROM hidden_activity_sessions WHERE hc_id = :hcId")
    suspend fun unhide(hcId: String)

    /**
     * End of the latest session. ARCH-15: looks only at sessions that started in the last two days of the data (the
     * start_ms index). A session longer than that is missed, which only makes the caller start a catch-up earlier.
     */
    @Query(
        """
        SELECT MAX(end_ms) FROM activity_sessions
        WHERE start_ms >= (SELECT MAX(start_ms) FROM activity_sessions) - 172800000
        """,
    )
    suspend fun latestSessionEnd(): Long?

    @Query("SELECT MIN(start_ms) FROM activity_sessions WHERE deleted_in_hc_ms IS NULL")
    fun observeEarliestSessionStart(): Flow<Long?>

    /** FIT-16: everything an export holds. */
    @Query("SELECT * FROM fitness_hourly")
    suspend fun allHours(): List<FitnessHourEntity>

    @Query("SELECT * FROM activity_sessions")
    suspend fun allSessions(): List<ActivitySessionEntity>

    @Query("SELECT * FROM activity_session_values")
    suspend fun allSessionValues(): List<ActivitySessionValueEntity>

    @Query("SELECT * FROM hidden_activity_sessions")
    suspend fun allHidden(): List<HiddenActivitySessionEntity>

    @Query("SELECT COUNT(*) FROM fitness_hourly")
    suspend fun hourCount(): Int

    @Query("SELECT COUNT(*) FROM activity_sessions")
    suspend fun sessionCount(): Int
}
