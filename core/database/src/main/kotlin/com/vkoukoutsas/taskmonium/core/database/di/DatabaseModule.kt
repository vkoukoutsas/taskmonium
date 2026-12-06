package com.vkoukoutsas.taskmonium.core.database.di

import android.content.Context
import androidx.room.Room
import com.vkoukoutsas.taskmonium.core.database.TaskmoniumDatabase
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.database.dao.CategoryDao
import com.vkoukoutsas.taskmonium.core.database.dao.FitnessDao
import com.vkoukoutsas.taskmonium.core.database.dao.GoalEntryDao
import com.vkoukoutsas.taskmonium.core.database.dao.HealthRecordDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageRuleDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.database.migration.ALL_MIGRATIONS
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseFiles
import com.vkoukoutsas.taskmonium.core.database.safety.KeepDamagedOpenHelperFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object DatabaseModule {

    @Provides
    @Singleton
    fun providesDatabase(@ApplicationContext context: Context): TaskmoniumDatabase {
        // RES-02: an older file is copied before Room migrates it, so a failed migration can be redone.
        DatabaseFiles.copyBeforeUpgrade(context)
        return Room.databaseBuilder(context, TaskmoniumDatabase::class.java, DatabaseFiles.NAME)
            .addMigrations(*ALL_MIGRATIONS)
            // RES-01: a damaged file is moved aside, never deleted.
            .openHelperFactory(KeepDamagedOpenHelperFactory(context))
            // NEVER fallbackToDestructiveMigration(): history older than a few days exists ONLY here.
            .build()
    }

    @Provides fun providesUsageSessionDao(db: TaskmoniumDatabase): UsageSessionDao = db.usageSessionDao()

    @Provides fun providesAppDao(db: TaskmoniumDatabase): AppDao = db.appDao()

    @Provides fun providesCategoryDao(db: TaskmoniumDatabase): CategoryDao = db.categoryDao()

    @Provides fun providesUsageRuleDao(db: TaskmoniumDatabase): UsageRuleDao = db.usageRuleDao()

    @Provides fun providesFitnessDao(db: TaskmoniumDatabase): FitnessDao = db.fitnessDao()

    @Provides fun providesGoalEntryDao(db: TaskmoniumDatabase): GoalEntryDao = db.goalEntryDao()

    @Provides fun providesHealthRecordDao(db: TaskmoniumDatabase): HealthRecordDao = db.healthRecordDao()
}
