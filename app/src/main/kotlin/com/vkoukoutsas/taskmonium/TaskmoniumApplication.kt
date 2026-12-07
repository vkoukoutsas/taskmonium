package com.vkoukoutsas.taskmonium

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.StrictMode
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.ApplicationScope
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.common.log.AppLog
import com.vkoukoutsas.taskmonium.core.common.log.LogLevel
import com.vkoukoutsas.taskmonium.core.common.log.LogcatSink
import com.vkoukoutsas.taskmonium.core.data.diagnostics.DiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.model.TextsHolder
import com.vkoukoutsas.taskmonium.core.ui.ResourceTexts
import com.vkoukoutsas.taskmonium.core.work.WorkInitializer
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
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

    @Inject lateinit var workInitializer: dagger.Lazy<WorkInitializer>

    @Inject lateinit var diagnostics: DiagnosticsRepository

    @Inject
    @field:ApplicationScope
    lateinit var applicationScope: CoroutineScope

    @Inject
    @field:Dispatcher(AppDispatchers.IO)
    lateinit var ioDispatcher: CoroutineDispatcher

    /** Lets WorkManager construct @HiltWorker classes (UsageIngestionWorker) with injected dependencies. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        // INFRA-11: first, so start-up can log. Release keeps warnings and errors only (A-LOG-1).
        AppLog.install(LogcatSink(if (debuggable) LogLevel.DEBUG else LogLevel.WARN))
        if (debuggable) enableStrictMode()
        super.onCreate()
        // I18N-01: durations, amounts and goal phrases built below the UI follow the app language.
        TextsHolder.install(ResourceTexts { resources })
        startBackgroundInit()
    }

    internal fun startBackgroundInit() {
        diagnostics.install() // D-4: crashes are kept on this phone for Settings → Diagnostics
        // REV-17: resolve WorkInitializer (and RuleCheckScheduler / Room DB) off the main thread.
        applicationScope.launch(ioDispatcher) { workInitializer.get().initialize() }
    }

    /** INFRA-10 / ARCH-10: debug builds log main-thread disk or network access and leaked closeables (no crash). */
    private fun enableStrictMode() {
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedSqlLiteObjects()
                .detectActivityLeaks()
                .penaltyLog()
                .build(),
        )
    }
}
