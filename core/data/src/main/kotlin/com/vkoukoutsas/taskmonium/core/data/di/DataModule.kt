package com.vkoukoutsas.taskmonium.core.data.di

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.diagnostics.DiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.data.diagnostics.LocalDiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.data.export.ExportRepository
import com.vkoukoutsas.taskmonium.core.data.export.ExportSource
import com.vkoukoutsas.taskmonium.core.data.export.ImportRepository
import com.vkoukoutsas.taskmonium.core.data.export.RoomExportSource
import com.vkoukoutsas.taskmonium.core.data.export.ZipExportRepository
import com.vkoukoutsas.taskmonium.core.data.export.ZipImportRepository
import com.vkoukoutsas.taskmonium.core.data.fitness.CatalogImporter
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthStore
import com.vkoukoutsas.taskmonium.core.data.fitness.HealthTypeImporter
import com.vkoukoutsas.taskmonium.core.data.fitness.RoomHealthStore
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestionPolicies
import com.vkoukoutsas.taskmonium.core.data.ingest.RoomIngestionPolicies
import com.vkoukoutsas.taskmonium.core.data.repository.AchievementRepository
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.AutoBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DatabaseBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultAchievementRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultAppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultCategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultFitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultGoalGroupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultNotificationLogRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultRuleResultRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DefaultUserDataRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DeleteAllDataRepository
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.GoalGroupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.LocalDatabaseBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.LocalDeleteAllDataRepository
import com.vkoukoutsas.taskmonium.core.data.repository.NotificationLogRepository
import com.vkoukoutsas.taskmonium.core.data.repository.OfflineFirstUsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.RuleResultRepository
import com.vkoukoutsas.taskmonium.core.data.repository.SafAutoBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.TrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.data.retention.UsageHistoryCleanup
import com.vkoukoutsas.taskmonium.core.data.retention.UsageRetentionCleaner
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthDataSource
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.ElementsIntoSet

/** Interface -> implementation bindings. Tests replace this module with fakes (@TestInstallIn). */
@Module
@InstallIn(SingletonComponent::class)
@Suppress("TooManyFunctions") // one binding per repository
internal abstract class DataModule {
    @Binds abstract fun bindsUsageRepository(impl: OfflineFirstUsageRepository): UsageRepository

    @Binds abstract fun bindsAppRepository(impl: DefaultAppRepository): AppRepository

    @Binds abstract fun bindsCategoryRepository(impl: DefaultCategoryRepository): CategoryRepository

    @Binds abstract fun bindsUsageRuleRepository(impl: DefaultUsageRuleRepository): UsageRuleRepository

    @Binds abstract fun bindsUserDataRepository(impl: DefaultUserDataRepository): UserDataRepository

    @Binds abstract fun bindsUsageHistoryCleanup(impl: UsageRetentionCleaner): UsageHistoryCleanup

    @Binds abstract fun bindsFitnessRepository(impl: DefaultFitnessRepository): FitnessRepository

    @Binds abstract fun bindsGoalEntryRepository(impl: DefaultGoalEntryRepository): GoalEntryRepository

    @Binds abstract fun bindsRuleResultRepository(impl: DefaultRuleResultRepository): RuleResultRepository

    @Binds abstract fun bindsAchievementRepository(impl: DefaultAchievementRepository): AchievementRepository

    @Binds abstract fun bindsGoalGroupRepository(impl: DefaultGoalGroupRepository): GoalGroupRepository

    @Binds abstract fun bindsIngestionPolicies(impl: RoomIngestionPolicies): IngestionPolicies

    @Binds abstract fun bindsTrackingPolicyRepository(impl: DefaultTrackingPolicyRepository): TrackingPolicyRepository

    @Binds abstract fun bindsDiagnosticsRepository(impl: LocalDiagnosticsRepository): DiagnosticsRepository

    @Binds
    abstract fun bindsDatabaseBackupRepository(impl: LocalDatabaseBackupRepository): DatabaseBackupRepository

    @Binds abstract fun bindsAutoBackupRepository(impl: SafAutoBackupRepository): AutoBackupRepository

    @Binds
    abstract fun bindsNotificationLogRepository(impl: DefaultNotificationLogRepository): NotificationLogRepository

    @Binds
    abstract fun bindsDeleteAllDataRepository(impl: LocalDeleteAllDataRepository): DeleteAllDataRepository
}

/** DATA-01: export in the open format (docs/EXPORT_FORMAT.md). */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class ExportModule {
    @Binds abstract fun bindsExportRepository(impl: ZipExportRepository): ExportRepository

    @Binds abstract fun bindsExportSource(impl: RoomExportSource): ExportSource

    @Binds abstract fun bindsImportRepository(impl: ZipImportRepository): ImportRepository
}

/**
 * HCD-03..10: the Health Connect store and one importer per catalog type. Kept apart so a fake DataModule leaves it in
 * place.
 */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class HealthImportModule {
    @Binds abstract fun bindsHealthStore(impl: RoomHealthStore): HealthStore

    companion object {
        @Provides
        @ElementsIntoSet
        fun providesImporters(
            source: HealthDataSource,
            store: HealthStore,
            timeSource: TimeSource,
        ): Set<HealthTypeImporter> = CatalogImporter.all(source, store, timeSource)
    }
}
