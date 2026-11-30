package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.vkoukoutsas.taskmonium.core.datastore.di.NotificationPrefs
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.LocalDate
import javax.inject.Inject

/**
 * GOAL-06: which rule notifications were already posted, so each one goes out once (a limit warning once per
 * threshold and window, a goal reminder once per day). Entries are stored as `key@epochDay` (the day they were sent)
 * and pruned after [KEEP_DAYS], longer than any month window.
 */
class NotificationLogDataSource @Inject constructor(@NotificationPrefs private val dataStore: DataStore<Preferences>) {

    suspend fun sentKeys(): Set<String> = entries().mapTo(HashSet()) { it.substringBeforeLast('@') }

    suspend fun markSent(keys: Collection<String>, today: LocalDate) {
        if (keys.isEmpty()) return
        val day = today.toEpochDay()
        val oldest = day - KEEP_DAYS
        dataStore.edit { prefs ->
            val kept = prefs[SENT].orEmpty().filter { entry ->
                (entry.substringAfterLast('@').toLongOrNull() ?: 0) >= oldest
            }
            prefs[SENT] = (kept + keys.map { "$it@$day" }).toSet()
        }
    }

    private suspend fun entries(): Set<String> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[SENT].orEmpty() }
        .first()

    private companion object {
        val SENT = stringSetPreferencesKey("sent")
        const val KEEP_DAYS = 40L
    }
}
