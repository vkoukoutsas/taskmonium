package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.vkoukoutsas.taskmonium.core.datastore.di.HealthSyncPrefs
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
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
    /** `HealthDataType.itemKeys` whose history is fully imported. */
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
    /** HCD-03: the type the import is reading now ([importCursorDay] and [importFloorDay] are its progress). */
    val importCurrentType: String? = null,
    /** HCD-03: Health Connect changes token, valid for exactly [changesTypes] (type keys). */
    val changesToken: String? = null,
    val changesTypes: Set<String> = emptySet(),
    /** REV-06: whether `READ_HEALTH_DATA_HISTORY` was granted when last checked; null = not yet recorded. */
    val historyGranted: Boolean? = null,
    /** REV-06: whether `READ_EXERCISE_ROUTES` was granted when last checked; null = not yet recorded. */
    val routesGranted: Boolean? = null,
    /** SYNC-01: the last successful catch-up that read every type (the daily re-read); null = never. */
    val lastFullReadAt: Long? = null,
)

/** HCD-03: how far the history import of one type got. Days are epoch days. */
data class TypeImportProgress(val cursorDay: Long? = null, val floorDay: Long? = null, val emptyChunksInRow: Long = 0)

/**
 * DataStore file `health_sync`. Like the ingestion checkpoint it is excluded from Android backup: after a restore the
 * import simply runs again over the restored rows (upserts, nothing deleted), and the catch-up starts from the
 * restored newest data.
 */
@Suppress("TooManyFunctions") // one atomic edit per sync step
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
                importCurrentType = p[CURRENT_TYPE],
                changesToken = p[CHANGES_TOKEN],
                changesTypes = p[CHANGES_TYPES].orEmpty(),
                historyGranted = p[HISTORY_GRANTED],
                routesGranted = p[ROUTES_GRANTED],
                lastFullReadAt = p[LAST_FULL_READ_AT],
            )
        }

    suspend fun current(): HealthSyncState = state.first()

    /** HCD-03: the saved progress of [typeKey]'s import; empty when it hasn't started. */
    suspend fun typeProgress(typeKey: String): TypeImportProgress = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            TypeImportProgress(p[cursorKey(typeKey)], p[floorKey(typeKey)], p[emptyKey(typeKey)] ?: 0)
        }
        .first()

    /**
     * HCD-03: an import started before per-type progress shared one cursor over steps and exercise. It becomes the
     * progress of each of [typeKeys], so neither reads those days again. Does nothing once adopted or when none is
     * left.
     */
    suspend fun adoptLegacyProgress(typeKeys: Set<String>) = edit { p ->
        val cursor = p[IMPORT_CURSOR]
        if (p[CURRENT_TYPE] != null || cursor == null || p[IMPORTING_ITEMS].isNullOrEmpty()) return@edit
        typeKeys.forEach { key ->
            p[cursorKey(key)] = cursor
            p[IMPORT_FLOOR]?.let { p[floorKey(key)] = it }
            p[emptyKey(key)] = p[EMPTY_CHUNKS] ?: 0
        }
        typeKeys.firstOrNull()?.let { p[CURRENT_TYPE] = it }
    }

    /** HCD-03: [typeKey]'s oldest day; also shown as the import's floor while it runs. */
    suspend fun setTypeFloor(typeKey: String, day: Long) = edit {
        it[floorKey(typeKey)] = day
        it[IMPORT_FLOOR] = day
        it[CURRENT_TYPE] = typeKey
    }

    /** HCD-03: after each chunk of [typeKey]. One atomic edit, so a stopped worker resumes exactly here. */
    suspend fun recordTypeChunk(typeKey: String, cursorDay: Long, emptyChunksInRow: Long) = edit {
        it[cursorKey(typeKey)] = cursorDay
        it[emptyKey(typeKey)] = emptyChunksInRow
        it[IMPORT_CURSOR] = cursorDay
        it[EMPTY_CHUNKS] = emptyChunksInRow
        it[CURRENT_TYPE] = typeKey
        it[RATE_LIMITED] = false
    }

    /** HCD-03: [typeKey] reached its oldest record: its [items] are imported; the next type starts from today. */
    suspend fun finishType(typeKey: String, items: Set<String>) = edit {
        it[IMPORTED_ITEMS] = it[IMPORTED_ITEMS].orEmpty() + items
        it[IMPORTING_ITEMS] = it[IMPORTING_ITEMS].orEmpty() - items
        it.remove(cursorKey(typeKey))
        it.remove(floorKey(typeKey))
        it.remove(emptyKey(typeKey))
        it.remove(IMPORT_CURSOR)
        it.remove(IMPORT_FLOOR)
        it.remove(CURRENT_TYPE)
        it[EMPTY_CHUNKS] = 0
    }

    /** HCD-03: [token] covers exactly [typeKeys]. */
    suspend fun setChangesToken(token: String, typeKeys: Set<String>) = edit {
        it[CHANGES_TOKEN] = token
        it[CHANGES_TYPES] = typeKeys
    }

    /** A new import for [items] from today back: clears the cursor and floor of the previous one. */
    suspend fun startImport(items: Set<String>) = edit {
        it[IMPORTING_ITEMS] = items
        it[IMPORT_DONE] = false
        it[EMPTY_CHUNKS] = 0
        it.remove(IMPORT_CURSOR)
        it.remove(IMPORT_FLOOR)
        it[RATE_LIMITED] = false
    }

    suspend fun setRateLimited() = edit { it[RATE_LIMITED] = true }

    /**
     * The run reached its end: nothing is running. Items still listed as importing (their permission went away) are
     * not imported; they come back when allowed again and resume at their type's saved progress.
     */
    suspend fun finishImport() = edit {
        it[IMPORTING_ITEMS] = emptySet()
        it[IMPORT_DONE] = true
        it[RATE_LIMITED] = false
        it.remove(IMPORT_CURSOR)
        it.remove(IMPORT_FLOOR)
        it.remove(CURRENT_TYPE)
    }

    /**
     * REV-06: records whether historical/route permissions are granted and re-opens the affected import items whenever
     * either capability is newly granted after an earlier connection without it.
     */
    suspend fun reconcileCapabilities(history: Boolean, routes: Boolean) = edit { p ->
        val historyNewlyGranted = history && p[HISTORY_GRANTED] == false
        val routesNewlyGranted = routes && p[ROUTES_GRANTED] == false
        if (historyNewlyGranted) {
            clearImportProgress(p)
            p[IMPORTED_ITEMS] = emptySet()
            p[IMPORTING_ITEMS] = emptySet()
            p[IMPORT_DONE] = false
            p[RATE_LIMITED] = false
        } else if (routesNewlyGranted) {
            val exerciseItems = HealthDataType.EXERCISE.itemKeys
            val hadExerciseImported = p[IMPORTED_ITEMS].orEmpty().any { it in exerciseItems }
            p[IMPORTED_ITEMS] = p[IMPORTED_ITEMS].orEmpty() - exerciseItems
            if (hadExerciseImported) p[IMPORT_DONE] = false
            clearTypeProgress(p, HealthDataType.EXERCISE.key)
        }
        p[HISTORY_GRANTED] = history
        p[ROUTES_GRANTED] = routes
    }

    /**
     * Settings → Re-import, and Delete fitness data: everything counts as not imported; the next import reads it all
     * again. Per-type progress and the changes token go too.
     */
    suspend fun resetImport() = edit { p ->
        p[IMPORTED_ITEMS] = emptySet()
        p[IMPORTING_ITEMS] = emptySet()
        p[IMPORT_DONE] = false
        p.remove(CHANGES_TOKEN)
        p.remove(CHANGES_TYPES)
        p.remove(HISTORY_GRANTED)
        p.remove(ROUTES_GRANTED)
        p.remove(LAST_FULL_READ_AT)
        clearImportProgress(p)
    }

    private fun clearImportProgress(p: MutablePreferences) {
        p.remove(IMPORT_CURSOR)
        p.remove(IMPORT_FLOOR)
        p.remove(CURRENT_TYPE)
        p[EMPTY_CHUNKS] = 0
        p.asMap().keys.filter { it.name.startsWith(TYPE_PREFIX) }.forEach { p.remove(it) }
    }

    private fun clearTypeProgress(p: MutablePreferences, typeKey: String) {
        p.remove(cursorKey(typeKey))
        p.remove(floorKey(typeKey))
        p.remove(emptyKey(typeKey))
        if (p[CURRENT_TYPE] == typeKey) {
            p.remove(IMPORT_CURSOR)
            p.remove(IMPORT_FLOOR)
            p.remove(CURRENT_TYPE)
            p[EMPTY_CHUNKS] = 0
        }
    }

    /** [fullRead]: SYNC-01, the run read every type (not only the ones Health Connect reported as changed). */
    suspend fun recordSync(at: Long, failed: Boolean, fullRead: Boolean = false) = edit {
        if (!failed) it[LAST_SYNC_AT] = at
        if (!failed && fullRead) it[LAST_FULL_READ_AT] = at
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
        val CURRENT_TYPE = stringPreferencesKey("import_current_type")
        val CHANGES_TOKEN = stringPreferencesKey("changes_token")
        val CHANGES_TYPES = stringSetPreferencesKey("changes_types")
        val HISTORY_GRANTED = booleanPreferencesKey("history_granted")
        val ROUTES_GRANTED = booleanPreferencesKey("routes_granted")
        val LAST_FULL_READ_AT = longPreferencesKey("last_full_read_at")

        const val TYPE_PREFIX = "type_"

        fun cursorKey(type: String) = longPreferencesKey("${TYPE_PREFIX}cursor_$type")
        fun floorKey(type: String) = longPreferencesKey("${TYPE_PREFIX}floor_$type")
        fun emptyKey(type: String) = longPreferencesKey("${TYPE_PREFIX}empty_$type")
    }
}
