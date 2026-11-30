package com.vkoukoutsas.taskmonium

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.vkoukoutsas.taskmonium.core.work.WorkInitializer
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Process-wide entry point. `@HiltAndroidApp` triggers generation of the app-level DI container.
 * Keep this class thin: heavy init here directly hurts cold-start time.
 */
@HiltAndroidApp
class TaskmoniumApplication :
    Application(),
    Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var workInitializer: WorkInitializer

    /** Lets WorkManager construct @HiltWorker classes (UsageIngestionWorker) with injected dependencies. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        workInitializer.initialize() // hourly ingestion, survives reboots
        // TODO(INFRA-10): StrictMode in debug builds to catch disk access on the main thread.
        // TODO(INFRA-11): logging (Timber) - debug vs release trees.
    }
}
