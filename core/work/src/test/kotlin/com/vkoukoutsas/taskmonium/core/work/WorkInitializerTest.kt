package com.vkoukoutsas.taskmonium.core.work

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.work.notifications.RuleNotifier
import com.vkoukoutsas.taskmonium.core.work.workers.AutoBackupWorker
import com.vkoukoutsas.taskmonium.core.work.workers.FitnessSyncWorker
import com.vkoukoutsas.taskmonium.core.work.workers.RuleCheckWorker
import com.vkoukoutsas.taskmonium.core.work.workers.UsageIngestionWorker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

/** ARCH-10: the periodic work is enqueued once per app version, not on every process start. D-6: the rule check. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkInitializerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setUp() {
        app.getSharedPreferences(WorkInitializer.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    @Test
    fun `the schedule is enqueued once and skipped on the next start`() {
        assertThat(initializer().scheduleIfChanged()).isTrue()
        assertThat(initializer().scheduleIfChanged()).isFalse() // a new process of the same version

        listOf(UsageIngestionWorker.UNIQUE_PERIODIC, FitnessSyncWorker.UNIQUE_PERIODIC).forEach { name ->
            assertThat(states(name)).containsExactly(WorkInfo.State.ENQUEUED)
        }
        assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).isEmpty() // D-6: only while a rule can notify
    }

    @Test
    fun `the rule check runs only while a rule can notify`() = runTest {
        val scheduler = RuleCheckScheduler(app, rules)
        assertThat(scheduler.needed().first()).isFalse()

        rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 60))
        assertThat(scheduler.needed().first()).isTrue()
        scheduler.apply(true)
        assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.ENQUEUED)

        rules.saveRule(rules.current().single().copy(enabled = false))
        assertThat(scheduler.needed().first()).isFalse()
        scheduler.apply(false)
        assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.CANCELLED)
    }

    @Test
    fun `a missing stamp schedules again`() {
        assertThat(initializer().scheduleIfChanged()).isTrue()
        app.getSharedPreferences("work_schedule", 0).edit().clear().commit()
        assertThat(initializer().scheduleIfChanged()).isTrue()
    }

    @Test
    fun `initialize defers RuleCheckScheduler resolution and scheduling off the calling thread`() {
        val dispatcher = StandardTestDispatcher()
        val testScope = TestScope(dispatcher)
        var schedulerResolved = false
        val workInitializer = initializer(
            ruleCheck = dagger.Lazy {
                schedulerResolved = true
                RuleCheckScheduler(app, rules)
            },
            scope = testScope.backgroundScope,
            io = dispatcher,
        )

        workInitializer.initialize()

        assertThat(schedulerResolved).isFalse()
        assertThat(states(UsageIngestionWorker.UNIQUE_PERIODIC)).isEmpty()
        assertThat(states(AutoBackupWorker.UNIQUE_PERIODIC)).isEmpty()

        testScope.testScheduler.runCurrent()

        assertThat(schedulerResolved).isTrue()
        assertThat(states(UsageIngestionWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.ENQUEUED)
        assertThat(states(AutoBackupWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.ENQUEUED)
    }

    @Test
    fun `initialize resolves RuleCheckScheduler and observes rules on the IO dispatcher thread`() = runBlocking {
        val ioExecutor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "work-init-io") }
        val io = ioExecutor.asCoroutineDispatcher()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val resolvedThread = CompletableDeferred<String>()
        val observedThread = CompletableDeferred<String>()
        val callerThread = Thread.currentThread().name
        val trackedRules = object : UsageRuleRepository by rules {
            override fun observeRules(): Flow<List<UsageRule>> {
                observedThread.complete(Thread.currentThread().name)
                return rules.observeRules()
            }
        }
        val workInitializer = initializer(
            ruleCheck = dagger.Lazy {
                resolvedThread.complete(Thread.currentThread().name)
                RuleCheckScheduler(app, trackedRules)
            },
            scope = scope,
            io = io,
        )

        try {
            workInitializer.initialize()

            assertThat(resolvedThread.isCompleted).isFalse()
            assertThat(observedThread.isCompleted).isFalse()

            val resolvedOn = withTimeout(5_000) { resolvedThread.await() }
            val observedOn = withTimeout(5_000) { observedThread.await() }
            // kotlinx.coroutines appends " @coroutine#N" to the thread name while a coroutine runs on it.
            assertThat(resolvedOn).startsWith("work-init-io")
            assertThat(observedOn).startsWith("work-init-io")
            assertThat(resolvedOn).isNotEqualTo(callerThread)
        } finally {
            scope.cancel()
            ioExecutor.shutdownNow()
        }
    }

    @Test
    fun `cold start skips WorkManager while an app update re-enqueues RuleCheckWorker`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 60))
        val dispatcher = StandardTestDispatcher(testScheduler)
        initializer(scope = backgroundScope, io = dispatcher).initialize()
        testScheduler.runCurrent()

        assertThat(states(UsageIngestionWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.ENQUEUED)
        assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.ENQUEUED)

        // Fresh WorkManager simulates a cold start without clearing persisted work_schedule prefs.
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        initializer(scope = backgroundScope, io = dispatcher).initialize()
        testScheduler.runCurrent()

        assertThat(states(UsageIngestionWorker.UNIQUE_PERIODIC)).isEmpty()
        assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).isEmpty()

        // An older stamp simulates an app update: periodic workers and RuleCheckWorker are re-enqueued.
        app.getSharedPreferences(WorkInitializer.PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(WorkInitializer.KEY_STAMP, "2:999")
            .commit()
        initializer(scope = backgroundScope, io = dispatcher).initialize()
        testScheduler.runCurrent()

        assertThat(states(UsageIngestionWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.ENQUEUED)
        assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.ENQUEUED)
    }

    private val rules = TestUsageRuleRepository()

    private fun states(name: String) =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(name).get().map { it.state }

    private fun initializer(
        ruleCheck: dagger.Lazy<RuleCheckScheduler> = dagger.Lazy { RuleCheckScheduler(app, rules) },
        scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined),
        io: CoroutineDispatcher = Dispatchers.Unconfined,
    ) = WorkInitializer(
        app,
        RuleNotifier(app),
        ruleCheck,
        scope,
        io,
    )
}
