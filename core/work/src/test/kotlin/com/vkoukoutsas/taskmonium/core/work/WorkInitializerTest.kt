package com.vkoukoutsas.taskmonium.core.work

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.work.notifications.RuleNotifier
import com.vkoukoutsas.taskmonium.core.work.workers.FitnessSyncWorker
import com.vkoukoutsas.taskmonium.core.work.workers.RuleCheckWorker
import com.vkoukoutsas.taskmonium.core.work.workers.UsageIngestionWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ARCH-10: the periodic work is enqueued once per app version, not on every process start. */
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

        val workManager = WorkManager.getInstance(app)
        listOf(
            UsageIngestionWorker.UNIQUE_PERIODIC,
            RuleCheckWorker.UNIQUE_PERIODIC,
            FitnessSyncWorker.UNIQUE_PERIODIC,
        ).forEach { name ->
            val infos = workManager.getWorkInfosForUniqueWork(name).get()
            assertThat(infos.map { it.state }).containsExactly(WorkInfo.State.ENQUEUED)
        }
    }

    @Test
    fun `a missing stamp schedules again`() {
        assertThat(initializer().scheduleIfChanged()).isTrue()
        app.getSharedPreferences("work_schedule", 0).edit().clear().commit()
        assertThat(initializer().scheduleIfChanged()).isTrue()
    }

    private fun initializer() =
        WorkInitializer(app, RuleNotifier(app), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)
}
