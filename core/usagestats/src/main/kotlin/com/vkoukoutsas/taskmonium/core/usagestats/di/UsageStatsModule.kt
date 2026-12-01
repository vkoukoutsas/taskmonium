package com.vkoukoutsas.taskmonium.core.usagestats.di

import com.vkoukoutsas.taskmonium.core.usagestats.AppOpsUsageAccessChecker
import com.vkoukoutsas.taskmonium.core.usagestats.AppStandbyReader
import com.vkoukoutsas.taskmonium.core.usagestats.InstalledAppsDataSource
import com.vkoukoutsas.taskmonium.core.usagestats.PackageManagerInstalledAppsDataSource
import com.vkoukoutsas.taskmonium.core.usagestats.SystemAppStandbyReader
import com.vkoukoutsas.taskmonium.core.usagestats.SystemUsageEventsDataSource
import com.vkoukoutsas.taskmonium.core.usagestats.UsageAccessChecker
import com.vkoukoutsas.taskmonium.core.usagestats.UsageEventsDataSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class UsageStatsModule {
    @Binds abstract fun bindsUsageEvents(impl: SystemUsageEventsDataSource): UsageEventsDataSource

    @Binds abstract fun bindsUsageAccess(impl: AppOpsUsageAccessChecker): UsageAccessChecker

    @Binds abstract fun bindsInstalledApps(impl: PackageManagerInstalledAppsDataSource): InstalledAppsDataSource

    @Binds abstract fun bindsAppStandby(impl: SystemAppStandbyReader): AppStandbyReader
}
