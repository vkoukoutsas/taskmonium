package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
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
 * REV-05: [recalculating] is set while a recalculation runs, so a run stopped half-way resumes in overwrite mode.
 * Kept in the user preferences file, which Android backup includes together with the database.
 */
class GoalResultsDataSource @Inject constructor(@UserPrefs private val dataStore: DataStore<Preferences>) {
    private val prefs: Flow<Preferences> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

    val finalThroughDay: Flow<Long?> = prefs.map { it[FINAL_THROUGH_DAY] }

    /** GOAL-19 / REV-05: a recalculation started and hasn't reached its last day yet. */
    val recalculating: Flow<Boolean> = prefs.map { it[RECALCULATING] ?: false }

    suspend fun setFinalThroughDay(epochDay: Long?) {
        dataStore.edit { if (epochDay == null) it.remove(FINAL_THROUGH_DAY) else it[FINAL_THROUGH_DAY] = epochDay }
    }

    /**
     * REV-05: moves the cursor to [epochDay] only if it is later (or there is none), read and written in one edit, so a
     * concurrent [setFinalThroughDay] or [startRecalculation] is never overwritten by a stale read.
     */
    suspend fun advanceFinalThroughDay(epochDay: Long) {
        dataStore.edit { p ->
            val current = p[FINAL_THROUGH_DAY]
            if (current == null || epochDay > current) p[FINAL_THROUGH_DAY] = epochDay
        }
    }

    /** GOAL-19 / REV-05: forgets the cursor and marks a recalculation as running, in one edit. */
    suspend fun startRecalculation() {
        dataStore.edit {
            it.remove(FINAL_THROUGH_DAY)
            it[RECALCULATING] = true
        }
    }

    /** REV-05: the recalculation reached its last day. */
    suspend fun finishRecalculation() {
        dataStore.edit { it.remove(RECALCULATING) }
    }

    private companion object {
        val FINAL_THROUGH_DAY = longPreferencesKey("goal_results_final_through_day")
        val RECALCULATING = booleanPreferencesKey("goal_results_recalculating")
    }
}
