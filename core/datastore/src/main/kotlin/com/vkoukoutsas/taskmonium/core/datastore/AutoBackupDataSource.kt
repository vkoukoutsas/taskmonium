package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.vkoukoutsas.taskmonium.core.datastore.di.AutoBackupPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject

/** The automatic backup as stored: the folder (a document tree URI) and the last run. */
data class AutoBackupState(
    val folderUri: String? = null,
    val folderName: String? = null,
    val lastBackupAt: Long? = null,
    val lastFailed: Boolean = false,
)

/**
 * DataStore file `auto_backup`. Not part of Android backup (data_extraction_rules.xml lists what is): the folder
 * permission belongs to this phone, so on a new phone automatic backup starts off.
 */
class AutoBackupDataSource @Inject constructor(@AutoBackupPrefs private val dataStore: DataStore<Preferences>) {
    val state: Flow<AutoBackupState> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p -> AutoBackupState(p[FOLDER_URI], p[FOLDER_NAME], p[LAST_BACKUP_AT], p[LAST_FAILED] ?: false) }

    suspend fun current(): AutoBackupState = state.first()

    /** A new folder starts a new schedule: the first copy is due at once. Null turns automatic backup off. */
    suspend fun setFolder(uri: String?, name: String?) {
        dataStore.edit { prefs ->
            prefs.clear()
            if (uri != null) {
                prefs[FOLDER_URI] = uri
                prefs[FOLDER_NAME] = name ?: "the chosen folder"
            }
        }
    }

    suspend fun recordSuccess(at: Long) {
        dataStore.edit {
            it[LAST_BACKUP_AT] = at
            it[LAST_FAILED] = false
        }
    }

    suspend fun recordFailure() {
        dataStore.edit { it[LAST_FAILED] = true }
    }

    private companion object {
        val FOLDER_URI = stringPreferencesKey("folder_uri")
        val FOLDER_NAME = stringPreferencesKey("folder_name")
        val LAST_BACKUP_AT = longPreferencesKey("last_backup_at")
        val LAST_FAILED = booleanPreferencesKey("last_failed")
    }
}
