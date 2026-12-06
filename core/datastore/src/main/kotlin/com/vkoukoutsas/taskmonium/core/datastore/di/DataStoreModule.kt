package com.vkoukoutsas.taskmonium.core.datastore.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import javax.inject.Qualifier
import javax.inject.Singleton

/** Separate files: resetting ingestion state never touches the user's settings (and vice versa). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class UserPrefs

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IngestionPrefs

/** GOAL-06: which rule notifications were posted (device-local bookkeeping). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class NotificationPrefs

/** FIT-06 / FIT-07: Health Connect import cursor and sync state (device-local bookkeeping). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class HealthSyncPrefs

/** D-2: the automatic backup folder and its last run (device-local: the folder permission is this phone's). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AutoBackupPrefs

@Module
@InstallIn(SingletonComponent::class)
internal object DataStoreModule {
    @Provides
    @Singleton
    @AutoBackupPrefs
    fun providesAutoBackupDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        resilientPreferences { context.preferencesDataStoreFile("auto_backup") }

    @Provides
    @Singleton
    @HealthSyncPrefs
    fun providesHealthSyncDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        resilientPreferences { context.preferencesDataStoreFile("health_sync") }

    @Provides
    @Singleton
    @UserPrefs
    fun providesUserPrefsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        resilientPreferences { context.preferencesDataStoreFile("user_prefs") }

    @Provides
    @Singleton
    @IngestionPrefs
    fun providesIngestionDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        resilientPreferences { context.preferencesDataStoreFile("ingestion") }

    @Provides
    @Singleton
    @NotificationPrefs
    fun providesNotificationDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        resilientPreferences { context.preferencesDataStoreFile("notifications") }
}

/**
 * RES-03: a damaged file (power loss, a partial restore) is replaced by empty preferences instead of failing every
 * read. Losing ingestion, notification or health-sync bookkeeping is safe by design (the ingestor distrusts a missing
 * checkpoint and protects stored rows); losing user_prefs resets settings only. Without this, a damaged user_prefs
 * would crash every launch and a damaged ingestion file would stop ingestion silently.
 */
internal fun resilientPreferences(
    scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    produceFile: () -> File,
): DataStore<Preferences> = PreferenceDataStoreFactory.create(
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    scope = scope,
    produceFile = produceFile,
)
