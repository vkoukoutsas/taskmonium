package com.vkoukoutsas.taskmonium.core.work.di

import com.vkoukoutsas.taskmonium.core.data.repository.FitnessImportScheduler
import com.vkoukoutsas.taskmonium.core.data.repository.WorkScheduleCanceller
import com.vkoukoutsas.taskmonium.core.work.WorkManagerScheduleCanceller
import com.vkoukoutsas.taskmonium.core.work.workers.WorkManagerFitnessImportScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class WorkModule {
    @Binds abstract fun bindsFitnessImportScheduler(impl: WorkManagerFitnessImportScheduler): FitnessImportScheduler

    @Binds abstract fun bindsWorkScheduleCanceller(impl: WorkManagerScheduleCanceller): WorkScheduleCanceller
}
