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
 * and pruned after their retention horizon: [KEEP_DAYS] for daily reminders, [WINDOW_KEEP_DAYS] for window alerts
 * (covering Yearly and up to 366-day Custom windows), and indefinitely for overdue one-off goals.
 */
class NotificationLogDataSource @Inject constructor(@NotificationPrefs private val dataStore: DataStore<Preferences>) {

    suspend fun sentKeys(): Set<String> = entries().mapTo(HashSet()) { it.substringBeforeLast('@') }

    suspend fun markSent(keys: Collection<String>, today: LocalDate) {
        if (keys.isEmpty()) return
        val day = today.toEpochDay()
        dataStore.edit { prefs ->
            val kept = prefs[SENT].orEmpty().filter { entry -> keepEntry(entry, day) }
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
        const val WINDOW_KEEP_DAYS = 370L

        fun keepEntry(entry: String, todayEpochDay: Long): Boolean {
            val key = entry.substringBeforeLast('@')
            val keepDays = retentionDays(key) ?: return true
            val sentDay = entry.substringAfterLast('@').toLongOrNull() ?: 0L
            return sentDay >= todayEpochDay - keepDays
        }

        fun retentionDays(key: String): Long? = when {
            "|overdue|" in key -> null
            "|warn|" in key || "|over|" in key || "|reached|" in key -> WINDOW_KEEP_DAYS
            else -> KEEP_DAYS
        }
    }
}
