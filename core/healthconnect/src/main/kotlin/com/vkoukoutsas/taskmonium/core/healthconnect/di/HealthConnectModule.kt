package com.vkoukoutsas.taskmonium.core.healthconnect.di

import com.vkoukoutsas.taskmonium.core.healthconnect.HealthConnectDataSource
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthConnectStatus
import com.vkoukoutsas.taskmonium.core.healthconnect.HealthDataSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class HealthConnectModule {
    @Binds abstract fun bindsHealthData(impl: HealthConnectDataSource): HealthDataSource

    @Binds abstract fun bindsHealthStatus(impl: HealthConnectDataSource): HealthConnectStatus
}
