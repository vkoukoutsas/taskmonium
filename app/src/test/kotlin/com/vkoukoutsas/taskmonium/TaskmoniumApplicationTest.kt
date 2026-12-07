package com.vkoukoutsas.taskmonium

import android.app.Application
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.data.diagnostics.DiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestDiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.work.RuleCheckScheduler
import com.vkoukoutsas.taskmonium.core.work.WorkInitializer
import com.vkoukoutsas.taskmonium.core.work.notifications.RuleNotifier
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

/** REV-17: startup defers WorkInitializer (and RuleCheckScheduler / Room DB) off the main thread. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class TaskmoniumApplicationTest {

    @Test
    fun `startBackgroundInit installs diagnostics synchronously and defers WorkInitializer resolution`() {
        val context = RuntimeEnvironment.getApplication()
        val dispatcher = StandardTestDispatcher()
        val testScope = TestScope(dispatcher)
        var diagnosticsInstalled = false
        var workInitializerResolved = false

        val app = TaskmoniumApplication().apply {
            diagnostics = object : DiagnosticsRepository by TestDiagnosticsRepository() {
                override fun install() {
                    diagnosticsInstalled = true
                }
            }
            applicationScope = testScope.backgroundScope
            ioDispatcher = dispatcher
            workInitializer = dagger.Lazy {
                workInitializerResolved = true
                WorkInitializer(
                    context = context,
                    notifier = RuleNotifier(context),
                    ruleCheck = dagger.Lazy { RuleCheckScheduler(context, TestUsageRuleRepository()) },
                    scope = testScope.backgroundScope,
                    io = dispatcher,
                )
            }
        }

        app.startBackgroundInit()

        assertThat(diagnosticsInstalled).isTrue()
        assertThat(workInitializerResolved).isFalse()

        testScope.testScheduler.runCurrent()

        assertThat(workInitializerResolved).isTrue()
    }

    @Test
    fun `startBackgroundInit resolves WorkInitializer on the injected IO dispatcher thread`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val ioExecutor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "app-startup-io") }
        val io = ioExecutor.asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val resolvedThread = CompletableDeferred<String>()
        val callerThread = Thread.currentThread().name

        try {
            val app = TaskmoniumApplication().apply {
                diagnostics = TestDiagnosticsRepository()
                applicationScope = scope
                ioDispatcher = io
                workInitializer = dagger.Lazy {
                    resolvedThread.complete(Thread.currentThread().name)
                    WorkInitializer(
                        context = context,
                        notifier = RuleNotifier(context),
                        ruleCheck = dagger.Lazy { RuleCheckScheduler(context, TestUsageRuleRepository()) },
                        scope = scope,
                        io = io,
                    )
                }
            }

            app.startBackgroundInit()

            assertThat(resolvedThread.isCompleted).isFalse()
            val threadName = withTimeout(5_000) { resolvedThread.await() }
            // kotlinx.coroutines appends " @coroutine#N" to the thread name while a coroutine runs on it.
            assertThat(threadName).isNotEqualTo(callerThread)
        } finally {
            scope.cancel()
            ioExecutor.shutdownNow()
        }
    }
}
