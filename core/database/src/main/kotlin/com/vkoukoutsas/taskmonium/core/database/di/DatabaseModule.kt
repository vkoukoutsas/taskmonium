package com.vkoukoutsas.taskmonium.core.database.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.vkoukoutsas.taskmonium.core.database.SensitiveHealthDatabase
import com.vkoukoutsas.taskmonium.core.database.TaskmoniumDatabase
import com.vkoukoutsas.taskmonium.core.database.dao.AchievementDao
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.database.dao.CategoryDao
import com.vkoukoutsas.taskmonium.core.database.dao.DeviceDao
import com.vkoukoutsas.taskmonium.core.database.dao.FitnessDao
import com.vkoukoutsas.taskmonium.core.database.dao.GoalEntryDao
import com.vkoukoutsas.taskmonium.core.database.dao.GoalGroupDao
import com.vkoukoutsas.taskmonium.core.database.dao.HealthRecordDao
import com.vkoukoutsas.taskmonium.core.database.dao.ImportDao
import com.vkoukoutsas.taskmonium.core.database.dao.PrivacyDao
import com.vkoukoutsas.taskmonium.core.database.dao.RetentionDao
import com.vkoukoutsas.taskmonium.core.database.dao.RuleResultDao
import com.vkoukoutsas.taskmonium.core.database.dao.SensitiveRecordDao
import com.vkoukoutsas.taskmonium.core.database.dao.UnlockEventDao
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

/** DNT-05: per connection, so erased usage does not stay readable in free pages of the file. */
internal object SecureDeleteCallback : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) {
        db.query("PRAGMA secure_delete = ON").close()
    }
}

// One provider per DAO.
@Suppress("TooManyFunctions")
@Module
@InstallIn(SingletonComponent::class)
internal object DatabaseModule {

    @Provides
    @Singleton
    fun providesDatabase(@ApplicationContext context: Context): TaskmoniumDatabase =
        Room.databaseBuilder(context, TaskmoniumDatabase::class.java, DatabaseFiles.NAME)
            .addMigrations(*ALL_MIGRATIONS)
            // RES-02 + RES-01: copy older DB before Room migrates it (off main thread on first open),
            // and move damaged files aside instead of deleting them.
            .openHelperFactory(
                CopyBeforeUpgradeOpenHelperFactory(context, KeepDamagedOpenHelperFactory(context)),
            )
            // DNT-05: deleted rows are overwritten in the file, not only unlinked.
            .addCallback(SecureDeleteCallback)
            // NEVER fallbackToDestructiveMigration(): history older than a few days exists ONLY here.
            .build()

    /**
     * HCD-09: the second database for cycle tracking and sexual activity. No RES-01/02 copies: those land in folders
     * that are backed up, and everything in this file can be read again from Health Connect.
     */
    @Provides
    @Singleton
    fun providesSensitiveDatabase(@ApplicationContext context: Context): SensitiveHealthDatabase =
        Room.databaseBuilder(context, SensitiveHealthDatabase::class.java, SensitiveHealthDatabase.NAME)
            // DNT-05 / REV-15: deleted rows are overwritten in the file, not only unlinked.
            .addCallback(SecureDeleteCallback)
            // NEVER fallbackToDestructiveMigration(): add a migration with each version.
            .build()

    @Provides
    fun providesSensitiveRecordDao(db: SensitiveHealthDatabase): SensitiveRecordDao = db.sensitiveRecordDao()

    @Provides fun providesUsageSessionDao(db: TaskmoniumDatabase): UsageSessionDao = db.usageSessionDao()

    @Provides fun providesAppDao(db: TaskmoniumDatabase): AppDao = db.appDao()

    @Provides fun providesCategoryDao(db: TaskmoniumDatabase): CategoryDao = db.categoryDao()

    @Provides fun providesUsageRuleDao(db: TaskmoniumDatabase): UsageRuleDao = db.usageRuleDao()

    @Provides fun providesFitnessDao(db: TaskmoniumDatabase): FitnessDao = db.fitnessDao()

    @Provides fun providesGoalEntryDao(db: TaskmoniumDatabase): GoalEntryDao = db.goalEntryDao()

    @Provides fun providesHealthRecordDao(db: TaskmoniumDatabase): HealthRecordDao = db.healthRecordDao()

    @Provides fun providesDeviceDao(db: TaskmoniumDatabase): DeviceDao = db.deviceDao()

    @Provides fun providesImportDao(db: TaskmoniumDatabase): ImportDao = db.importDao()

    @Provides fun providesRuleResultDao(db: TaskmoniumDatabase): RuleResultDao = db.ruleResultDao()

    @Provides fun providesAchievementDao(db: TaskmoniumDatabase): AchievementDao = db.achievementDao()

    @Provides fun providesGoalGroupDao(db: TaskmoniumDatabase): GoalGroupDao = db.goalGroupDao()

    @Provides fun providesPrivacyDao(db: TaskmoniumDatabase): PrivacyDao = db.privacyDao()

    @Provides fun providesUnlockEventDao(db: TaskmoniumDatabase): UnlockEventDao = db.unlockEventDao()

    @Provides fun providesRetentionDao(db: TaskmoniumDatabase): RetentionDao = db.retentionDao()
}

/**
 * REV-17 / RES-02: defers [DatabaseFiles.copyBeforeUpgrade] until Room opens the SQLite file for the first time,
 * instead of doing synchronous disk/SQLite I/O during Hilt graph creation on the main thread.
 */
internal class CopyBeforeUpgradeOpenHelperFactory(
    private val context: Context,
    private val delegate: SupportSQLiteOpenHelper.Factory,
) : SupportSQLiteOpenHelper.Factory {

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        CopyBeforeUpgradeOpenHelper(context, delegate.create(configuration))
}

private class CopyBeforeUpgradeOpenHelper(
    private val context: Context,
    private val delegate: SupportSQLiteOpenHelper,
) : SupportSQLiteOpenHelper by delegate {

    private val lock = Any()

    @Volatile
    private var checked = false

    override val writableDatabase: SupportSQLiteDatabase
        get() {
            ensureCopiedBeforeUpgrade()
            return delegate.writableDatabase
        }

    override val readableDatabase: SupportSQLiteDatabase
        get() {
            ensureCopiedBeforeUpgrade()
            return delegate.readableDatabase
        }

    private fun ensureCopiedBeforeUpgrade() {
        if (checked) return
        synchronized(lock) {
            if (!checked) {
                DatabaseFiles.copyBeforeUpgrade(context)
                checked = true
            }
        }
    }
}
