package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.vkoukoutsas.taskmonium.core.datastore.di.UserPrefs
import com.vkoukoutsas.taskmonium.core.model.LastSeenProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.LocalDate
import javax.inject.Inject

/** GOAL-17: the hero ring's value when the Goals tab was last left, as "uid|window start epoch day|used". */
class GoalSeenDataSource @Inject constructor(@UserPrefs private val dataStore: DataStore<Preferences>) {
    val lastSeenHero: Flow<LastSeenProgress?> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { decode(it[KEY]) }

    suspend fun setLastSeenHero(seen: LastSeenProgress) {
        dataStore.edit { it[KEY] = encode(seen) }
    }

    internal companion object {
        private val KEY = stringPreferencesKey("hero_last_seen")
        private const val SEPARATOR = "|"
        private const val FIELDS = 3

        fun encode(seen: LastSeenProgress): String =
            listOf(seen.ruleUid, seen.windowStart?.toEpochDay()?.toString().orEmpty(), seen.used.toString())
                .joinToString(SEPARATOR)

        /** Anything unreadable is "never seen". */
        fun decode(text: String?): LastSeenProgress? {
            val fields = text?.split(SEPARATOR)?.takeIf { it.size == FIELDS && it[0].isNotBlank() }
            val used = fields?.get(2)?.toLongOrNull() ?: return null
            return LastSeenProgress(fields[0], fields[1].toLongOrNull()?.let(LocalDate::ofEpochDay), used)
        }
    }
}
