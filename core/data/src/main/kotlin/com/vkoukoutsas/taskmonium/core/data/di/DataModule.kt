package com.vkoukoutsas.taskmonium.core.data.di

import com.vkoukoutsas.taskmonium.core.data.diagnostics.DiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.data.diagnostics.LocalDiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.data.fitness.ExerciseImporter
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthTypeImporter
import com.vkoukoutsas.taskmonium.core.data.fitness.StepsImporter
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.AutoBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DatabaseBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultAppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultCategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultFitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultNotificationLogRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultUserDataRepository
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.LocalDatabaseBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.NotificationLogRepository
import com.vkoukoutsas.taskmonium.core.data.repository.OfflineFirstUsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.SafAutoBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Interface -> implementation bindings. Tests replace this module with fakes (@TestInstallIn). */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class DataModule {
    @Binds abstract fun bindsUsageRepository(impl: OfflineFirstUsageRepository): UsageRepository

    @Binds abstract fun bindsAppRepository(impl: DefaultAppRepository): AppRepository

    @Binds abstract fun bindsCategoryRepository(impl: DefaultCategoryRepository): CategoryRepository

    @Binds abstract fun bindsUsageRuleRepository(impl: DefaultUsageRuleRepository): UsageRuleRepository

    @Binds abstract fun bindsUserDataRepository(impl: DefaultUserDataRepository): UserDataRepository

    @Binds abstract fun bindsFitnessRepository(impl: DefaultFitnessRepository): FitnessRepository

    @Binds abstract fun bindsGoalEntryRepository(impl: DefaultGoalEntryRepository): GoalEntryRepository

    @Binds abstract fun bindsDiagnosticsRepository(impl: LocalDiagnosticsRepository): DiagnosticsRepository

    @Binds
    abstract fun bindsDatabaseBackupRepository(impl: LocalDatabaseBackupRepository): DatabaseBackupRepository

    @Binds abstract fun bindsAutoBackupRepository(impl: SafAutoBackupRepository): AutoBackupRepository

    @Binds
    abstract fun bindsNotificationLogRepository(impl: DefaultNotificationLogRepository): NotificationLogRepository
}

/** HCD-03: one importer per Health Connect type the sync reads. Kept apart so a fake DataModule leaves it in place. */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class HealthImportModule {
    @Binds @IntoSet
    abstract fun bindsStepsImporter(impl: StepsImporter): HealthTypeImporter

    @Binds @IntoSet
    abstract fun bindsExerciseImporter(impl: ExerciseImporter): HealthTypeImporter
}
