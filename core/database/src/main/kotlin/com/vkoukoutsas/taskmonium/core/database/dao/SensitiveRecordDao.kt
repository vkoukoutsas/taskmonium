package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordValueEntity
import kotlinx.coroutines.flow.Flow

private const val SENSITIVE_ID_CHUNK = 500

/**
 * HCD-09: cycle tracking and sexual activity in `health_sensitive.db`. Like [HealthRecordDao]: the sync only adds or
 * updates (a record's fields are replaced as a whole) and marks deletions; [deleteAll] is "Delete fitness data".
 */
@Dao
@Suppress("TooManyFunctions") // writes, reads and the deletion marks of the sensitive tables
interface SensitiveRecordDao {
    /** HCD-12: shown records per type, for Settings' counts. */
    @Query(
        "SELECT record_type AS `key`, COUNT(*) AS count FROM sensitive_records WHERE deleted_in_hc_ms IS NULL " +
            "GROUP BY record_type",
    )
    fun observeRecordCounts(): Flow<List<KeyCount>>

    @Upsert
    suspend fun upsertRecords(records: List<SensitiveRecordEntity>)

    @Insert
    suspend fun insertValues(values: List<SensitiveRecordValueEntity>)

    @Query("DELETE FROM sensitive_record_values WHERE record_id IN (:recordIds)")
    suspend fun deleteValues(recordIds: List<String>)

    /** Records and their fields in one transaction; an updated record's fields are replaced by [values]. */
    @Transaction
    suspend fun upsertRecordsWithValues(
        records: List<SensitiveRecordEntity>,
        values: List<SensitiveRecordValueEntity>,
    ) {
        if (records.isEmpty()) return
        upsertRecords(records)
        records.map { it.hcId }.chunked(SENSITIVE_ID_CHUNK).forEach { deleteValues(it) }
        values.chunked(SENSITIVE_ID_CHUNK).forEach { insertValues(it) }
    }

    /** Records of [recordType] starting in `[fromMs, toMs)`, oldest first; deleted ones left out. */
    @Query(
        """
        SELECT * FROM sensitive_records
        WHERE record_type = :recordType AND start_ms >= :fromMs AND start_ms < :toMs AND deleted_in_hc_ms IS NULL
        ORDER BY start_ms
        """,
    )
    fun observeRecords(recordType: String, fromMs: Long, toMs: Long): Flow<List<SensitiveRecordEntity>>

    @Query("SELECT * FROM sensitive_record_values WHERE record_id IN (:recordIds)")
    suspend fun valuesOfChunk(recordIds: List<String>): List<SensitiveRecordValueEntity>

    suspend fun valuesOf(recordIds: List<String>): List<SensitiveRecordValueEntity> =
        recordIds.distinct().chunked(SENSITIVE_ID_CHUNK).flatMap { valuesOfChunk(it) }

    @Query("SELECT MAX(start_ms) FROM sensitive_records WHERE record_type = :recordType")
    suspend fun latestRecordStart(recordType: String): Long?

    @Query("SELECT COUNT(*) FROM sensitive_records WHERE record_type = :recordType")
    suspend fun recordCount(recordType: String): Int

    @Query("UPDATE sensitive_records SET deleted_in_hc_ms = :atMs WHERE hc_id IN (:ids) AND deleted_in_hc_ms IS NULL")
    suspend fun markDeletedChunk(ids: List<String>, atMs: Long): Int

    /** H5 / HCD-13: hides records deleted in Health Connect; the rows stay. The number of records marked. */
    @Transaction
    suspend fun markDeleted(ids: Collection<String>, atMs: Long): Int =
        ids.toList().chunked(SENSITIVE_ID_CHUNK).sumOf { markDeletedChunk(it, atMs) }

    @Query("DELETE FROM sensitive_record_values")
    suspend fun deleteAllValues()

    @Query("DELETE FROM sensitive_records")
    suspend fun deleteAllRecords()

    @Transaction
    suspend fun deleteAllRows() {
        deleteAllValues()
        deleteAllRecords()
    }

    @RawQuery
    suspend fun pragma(query: SupportSQLiteQuery): Int

    /**
     * DNT-05 / REV-15: copy the write-ahead log into the database file and truncate it, so erased rows do not linger
     * in the log (secure_delete overwrites them in the file). Returns 1 when a reader kept it busy.
     */
    suspend fun checkpointLog(): Int = pragma(SimpleSQLiteQuery("PRAGMA wal_checkpoint(TRUNCATE)"))

    /** Delete fitness data (PROD-12 B) covers this database too, followed by a WAL checkpoint (REV-15). */
    suspend fun deleteAll() {
        deleteAllRows()
        checkpointLog()
    }
}
