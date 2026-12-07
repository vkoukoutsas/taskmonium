package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import com.vkoukoutsas.taskmonium.core.datastore.di.IngestionPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject

/**
 * Ingestion state of THIS installation. The file is deliberately excluded from Android backup and device transfer
 * (data_extraction_rules.xml), so after a restore both values are absent and the ingester treats the restored rows as
 * history of unknown provenance (TRK-14, docs/USAGE_TRACKING.md#ingestion).
 *
 * - `lastIngestedAt`: when ingestion last ran successfully (wall-clock millis). The next run recomputes from the
 *   START OF THAT DAY, so sessions crossing midnight or still open at the last run are always completed correctly.
 * - `protectedUntil`: stored time before this instant is never rewritten. Set by a run whose OS log coverage could
 *   not be trusted (first run, restore, long gap), so later refreshes can't replace history that run kept.
 */
class IngestionCheckpointDataSource @Inject constructor(
    @IngestionPrefs private val dataStore: DataStore<Preferences>,
) {
    private val prefs: Flow<Preferences> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }

    val lastIngestedAt: Flow<Long?> = prefs.map { it[LAST_INGESTED_AT] }

    suspend fun lastIngestedAtNow(): Long? = lastIngestedAt.first()

    suspend fun protectedUntilNow(): Long? = prefs.first()[PROTECTED_UNTIL]

    suspend fun setLastIngestedAt(millis: Long) {
        dataStore.edit { it[LAST_INGESTED_AT] = millis }
    }

    /** Records a successful run in one atomic edit. [protectedUntil] only ever moves the floor forward. */
    suspend fun recordSuccess(ingestedAt: Long, protectedUntil: Long?) {
        dataStore.edit { prefs ->
            prefs[LAST_INGESTED_AT] = ingestedAt
            if (protectedUntil != null) {
                prefs[PROTECTED_UNTIL] = maxOf(protectedUntil, prefs[PROTECTED_UNTIL] ?: Long.MIN_VALUE)
            }
        }
    }

    /**
     * D-2 restore: the restored database is history of unknown provenance, like after an Android restore. Without a
     * checkpoint the next run is untrusted: it reads all the OS still keeps and protects the stored rows.
     */
    suspend fun clear() {
        dataStore.edit { it.clear() }
    }

    private companion object {
        val LAST_INGESTED_AT = longPreferencesKey("last_ingested_at")
        val PROTECTED_UNTIL = longPreferencesKey("protected_until")
    }
}
