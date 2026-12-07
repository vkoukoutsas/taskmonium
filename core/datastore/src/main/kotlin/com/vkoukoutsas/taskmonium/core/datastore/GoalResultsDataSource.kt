package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import com.vkoukoutsas.taskmonium.core.datastore.di.UserPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject

/**
 * GOAL-10 / GOAL-18: the last local day (epoch day) whose goal windows were made final. Null = goal history was never
 * worked out on this phone (or was reset for a recalculation, GOAL-19): the next run is the one-time backfill.
 * Kept in the user preferences file, which Android backup includes together with the database.
 */
class GoalResultsDataSource @Inject constructor(@UserPrefs private val dataStore: DataStore<Preferences>) {
    val finalThroughDay: Flow<Long?> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[FINAL_THROUGH_DAY] }

    suspend fun setFinalThroughDay(epochDay: Long?) {
        dataStore.edit { if (epochDay == null) it.remove(FINAL_THROUGH_DAY) else it[FINAL_THROUGH_DAY] = epochDay }
    }

    private companion object {
        val FINAL_THROUGH_DAY = longPreferencesKey("goal_results_final_through_day")
    }
}
