package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.vkoukoutsas.taskmonium.core.datastore.di.HealthSyncPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject

/** Where the Health Connect import and sync stand (FIT-06 / FIT-07). Days are epoch days. */
data class HealthSyncState(
    /** The history import ran to its end for [importedItems]. */
    val importDone: Boolean = false,
    /** Oldest day imported so far (the import goes newest first); null = not started. */
    val importCursorDay: Long? = null,
    /** Oldest day Health Connect has (the import's end); null = not known yet. */
    val importFloorDay: Long? = null,
    /** `TrackedFitnessData.itemKeys` whose history is fully imported. */
    val importedItems: Set<String> = emptySet(),
    /** Items the running import reads; empty = none running. */
    val importingItems: Set<String> = emptySet(),
    /** Empty 7-day chunks in a row, for the fallback stop when the oldest record is unknown. */
    val emptyChunksInRow: Long = 0,
    val importRateLimited: Boolean = false,
    val lastSyncAt: Long? = null,
    val lastSyncFailed: Boolean = false,
    /** Settings → Disconnect: data kept, reading stopped. */
    val disconnectedAt: Long? = null,
)

/**
 * DataStore file `health_sync`. Like the ingestion checkpoint it is excluded from Android backup: after a restore the
 * import simply runs again over the restored rows (upserts, nothing deleted), and the catch-up starts from the
 * restored newest data.
 */
class HealthSyncDataSource @Inject constructor(@HealthSyncPrefs private val dataStore: DataStore<Preferences>) {
    val state: Flow<HealthSyncState> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            HealthSyncState(
                importDone = p[IMPORT_DONE] ?: false,
                importCursorDay = p[IMPORT_CURSOR],
                importFloorDay = p[IMPORT_FLOOR],
                importedItems = p[IMPORTED_ITEMS].orEmpty(),
                importingItems = p[IMPORTING_ITEMS].orEmpty(),
                emptyChunksInRow = p[EMPTY_CHUNKS] ?: 0,
                importRateLimited = p[RATE_LIMITED] ?: false,
                lastSyncAt = p[LAST_SYNC_AT],
                lastSyncFailed = p[LAST_SYNC_FAILED] ?: false,
                disconnectedAt = p[DISCONNECTED_AT],
            )
        }

    suspend fun current(): HealthSyncState = state.first()

    /** A new import for [items] from today back: clears the cursor and floor of the previous one. */
    suspend fun startImport(items: Set<String>) = edit {
        it[IMPORTING_ITEMS] = items
        it[IMPORT_DONE] = false
        it[EMPTY_CHUNKS] = 0
        it.remove(IMPORT_CURSOR)
        it.remove(IMPORT_FLOOR)
        it[RATE_LIMITED] = false
    }

    suspend fun setFloor(day: Long?) = edit { if (day == null) it.remove(IMPORT_FLOOR) else it[IMPORT_FLOOR] = day }

    /** After each chunk: the import reached [cursorDay]. One atomic edit, so a stopped worker resumes exactly here. */
    suspend fun recordChunk(cursorDay: Long, emptyChunksInRow: Long) = edit {
        it[IMPORT_CURSOR] = cursorDay
        it[EMPTY_CHUNKS] = emptyChunksInRow
        it[RATE_LIMITED] = false
    }

    suspend fun setRateLimited() = edit { it[RATE_LIMITED] = true }

    /** The import reached its end: [items] are imported, nothing is running. */
    suspend fun finishImport(items: Set<String>) = edit {
        it[IMPORTED_ITEMS] = it[IMPORTED_ITEMS].orEmpty() + items
        it[IMPORTING_ITEMS] = emptySet()
        it[IMPORT_DONE] = true
        it[RATE_LIMITED] = false
    }

    /** Settings → Re-import: everything counts as not imported; the next import reads it all again. */
    suspend fun resetImport() = edit {
        it[IMPORTED_ITEMS] = emptySet()
        it[IMPORTING_ITEMS] = emptySet()
        it[IMPORT_DONE] = false
        it.remove(IMPORT_CURSOR)
        it.remove(IMPORT_FLOOR)
        it[EMPTY_CHUNKS] = 0
    }

    suspend fun recordSync(at: Long, failed: Boolean) = edit {
        if (!failed) it[LAST_SYNC_AT] = at
        it[LAST_SYNC_FAILED] = failed
    }

    suspend fun setDisconnected(at: Long?) =
        edit { if (at == null) it.remove(DISCONNECTED_AT) else it[DISCONNECTED_AT] = at }

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        dataStore.edit { block(it) }
    }

    private companion object {
        val IMPORT_DONE = booleanPreferencesKey("import_done")
        val IMPORT_CURSOR = longPreferencesKey("import_cursor_day")
        val IMPORT_FLOOR = longPreferencesKey("import_floor_day")
        val IMPORTED_ITEMS = stringSetPreferencesKey("imported_items")
        val IMPORTING_ITEMS = stringSetPreferencesKey("importing_items")
        val EMPTY_CHUNKS = longPreferencesKey("empty_chunks_in_row")
        val RATE_LIMITED = booleanPreferencesKey("import_rate_limited")
        val LAST_SYNC_AT = longPreferencesKey("last_sync_at")
        val LAST_SYNC_FAILED = booleanPreferencesKey("last_sync_failed")
        val DISCONNECTED_AT = longPreferencesKey("disconnected_at")
    }
}
