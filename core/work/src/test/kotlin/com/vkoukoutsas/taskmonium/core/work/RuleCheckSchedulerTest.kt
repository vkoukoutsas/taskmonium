package com.vkoukoutsas.taskmonium.core.work

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.work.workers.RuleCheckWorker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** REV-17: cold-start WorkManager IPC avoidance when persisted rule-check state matches. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RuleCheckSchedulerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val rules = TestUsageRuleRepository()
    private val prefs get() = app.getSharedPreferences(WorkInitializer.PREFS, Context.MODE_PRIVATE)

    @Before
    fun setUp() {
        prefs.edit().clear().commit()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    @Test
    fun `cold start skips cancelUniqueWork when false is already persisted`() = runTest(UnconfinedTestDispatcher()) {
        // Sentinel work in WorkManager would be cancelled if apply(false) made WorkManager IPCs.
        WorkManager.getInstance(app).enqueueUniquePeriodicWork(
            RuleCheckWorker.UNIQUE_PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            RuleCheckWorker.periodicRequest(),
        )
        prefs.edit().putBoolean(RuleCheckScheduler.KEY_NEEDED, false).commit()

        val scheduler = RuleCheckScheduler(app, rules)
        backgroundScope.launch { scheduler.follow() }

        assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.ENQUEUED)

        // When a notifying rule is later saved, follow() transitions to true and updates WorkManager.
        rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 60))
        assertThat(prefs.getBoolean(RuleCheckScheduler.KEY_NEEDED, false)).isTrue()
        assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.ENQUEUED)

        // Disabling the rule transitions true -> false and cancels WorkManager work.
        rules.saveRule(rules.current().single().copy(enabled = false))
        assertThat(prefs.getBoolean(RuleCheckScheduler.KEY_NEEDED, true)).isFalse()
        assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.CANCELLED)
    }

    @Test
    fun `cold start skips enqueueUniquePeriodicWork when true is already persisted`() =
        runTest(UnconfinedTestDispatcher()) {
            rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 60))
            prefs.edit().putBoolean(RuleCheckScheduler.KEY_NEEDED, true).commit()

            val scheduler = RuleCheckScheduler(app, rules)
            backgroundScope.launch { scheduler.follow() }

            // WorkManager was empty at start; skipping the redundant enqueue leaves it empty.
            assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).isEmpty()

            // When needed actually changes (true -> false -> true), WorkManager is updated.
            rules.saveRule(rules.current().single().copy(enabled = false))
            assertThat(prefs.getBoolean(RuleCheckScheduler.KEY_NEEDED, true)).isFalse()

            rules.saveRule(rules.current().single().copy(enabled = true))
            assertThat(prefs.getBoolean(RuleCheckScheduler.KEY_NEEDED, false)).isTrue()
            assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.ENQUEUED)
        }

    @Test
    fun `first start without recorded state cancels periodic and predicted work and persists false`() =
        runTest(UnconfinedTestDispatcher()) {
            val workManager = WorkManager.getInstance(app)
            workManager.enqueueUniquePeriodicWork(
                RuleCheckWorker.UNIQUE_PERIODIC,
                ExistingPeriodicWorkPolicy.UPDATE,
                RuleCheckWorker.periodicRequest(),
            )
            workManager.enqueueUniqueWork(
                RuleCheckWorker.UNIQUE_PREDICTED,
                ExistingWorkPolicy.REPLACE,
                // A delay keeps the test executor from running (and failing) the worker before it is cancelled.
                OneTimeWorkRequestBuilder<RuleCheckWorker>().setInitialDelay(1, TimeUnit.HOURS).build(),
            )

            val scheduler = RuleCheckScheduler(app, rules)
            backgroundScope.launch { scheduler.follow() }

            assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).containsExactly(WorkInfo.State.CANCELLED)
            assertThat(states(RuleCheckWorker.UNIQUE_PREDICTED)).containsExactly(WorkInfo.State.CANCELLED)
            assertThat(prefs.contains(RuleCheckScheduler.KEY_NEEDED)).isTrue()
            assertThat(prefs.getBoolean(RuleCheckScheduler.KEY_NEEDED, true)).isFalse()
        }

    @Test
    fun `archived rules keep ruleCheckNeeded false without enqueuing work`() = runTest(UnconfinedTestDispatcher()) {
        rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 60, archivedAt = 1234L))

        val scheduler = RuleCheckScheduler(app, rules)
        backgroundScope.launch { scheduler.follow() }

        assertThat(states(RuleCheckWorker.UNIQUE_PERIODIC)).isEmpty()
        assertThat(prefs.contains(RuleCheckScheduler.KEY_NEEDED)).isTrue()
        assertThat(prefs.getBoolean(RuleCheckScheduler.KEY_NEEDED, true)).isFalse()
    }

    private fun states(name: String) =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(name).get().map { it.state }
}
