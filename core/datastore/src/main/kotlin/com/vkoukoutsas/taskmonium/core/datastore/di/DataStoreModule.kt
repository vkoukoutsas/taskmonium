package com.vkoukoutsas.taskmonium.core.datastore.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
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

@Module
@InstallIn(SingletonComponent::class)
internal object DataStoreModule {
    @Provides
    @Singleton
    @HealthSyncPrefs
    fun providesHealthSyncDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("health_sync") }

    @Provides
    @Singleton
    @UserPrefs
    fun providesUserPrefsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("user_prefs") }

    @Provides
    @Singleton
    @IngestionPrefs
    fun providesIngestionDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("ingestion") }

    @Provides
    @Singleton
    @NotificationPrefs
    fun providesNotificationDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("notifications") }
}
