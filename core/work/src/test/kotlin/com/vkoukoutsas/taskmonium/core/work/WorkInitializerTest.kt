package com.vkoukoutsas.taskmonium.core.work

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.work.notifications.RuleNotifier
import com.vkoukoutsas.taskmonium.core.work.workers.FitnessSyncWorker
import com.vkoukoutsas.taskmonium.core.work.workers.RuleCheckWorker
import com.vkoukoutsas.taskmonium.core.work.workers.UsageIngestionWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ARCH-10: the periodic work is enqueued once per app version, not on every process start. D-6: the rule check. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkInitializerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setUp() {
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

    private val rules = TestUsageRuleRepository()

    private fun states(name: String) =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(name).get().map { it.state }

    private fun initializer() = WorkInitializer(
        app,
        RuleNotifier(app),
        RuleCheckScheduler(app, rules),
        CoroutineScope(Dispatchers.Unconfined),
        Dispatchers.Unconfined,
    )
}
