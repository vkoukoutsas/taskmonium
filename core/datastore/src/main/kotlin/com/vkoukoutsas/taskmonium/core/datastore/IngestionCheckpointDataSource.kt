package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import com.vkoukoutsas.taskmonium.core.datastore.di.IngestionPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Remembers when ingestion last ran successfully (wall-clock millis).
 * The next run recomputes from the START OF THAT DAY, so sessions crossing midnight or still open
 * at the last run are always completed correctly (see docs/USAGE_TRACKING.md#ingestion).
 */
class IngestionCheckpointDataSource @Inject constructor(
    @IngestionPrefs private val dataStore: DataStore<Preferences>,
) {
    val lastIngestedAt: Flow<Long?> = dataStore.data.map { it[LAST_INGESTED_AT] }

    suspend fun lastIngestedAtNow(): Long? = lastIngestedAt.first()

    suspend fun setLastIngestedAt(millis: Long) {
        dataStore.edit { it[LAST_INGESTED_AT] = millis }
    }

    private companion object {
        val LAST_INGESTED_AT = longPreferencesKey("last_ingested_at")
    }
}
