package com.vkoukoutsas.taskmonium.core.work

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.work.notifications.RuleNotifier
import com.vkoukoutsas.taskmonium.core.work.workers.AutoBackupWorker
import com.vkoukoutsas.taskmonium.core.work.workers.FitnessHistoryImportWorker
import com.vkoukoutsas.taskmonium.core.work.workers.FitnessSyncWorker
import com.vkoukoutsas.taskmonium.core.work.workers.RuleCheckWorker
import com.vkoukoutsas.taskmonium.core.work.workers.UsageIngestionWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkScheduleCancellerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setUp() {
        app.getSharedPreferences(WorkInitializer.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    @Test
    fun `cancelAll cancels every scheduled job and clears work_schedule prefs`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val initializer = WorkInitializer(
            context = app,
            notifier = RuleNotifier(app),
            ruleCheck = dagger.Lazy { RuleCheckScheduler(app, TestUsageRuleRepository()) },
            scope = CoroutineScope(Dispatchers.Unconfined),
            io = dispatcher,
        )
        assertThat(initializer.scheduleIfChanged()).isTrue()

        val workManager = WorkManager.getInstance(app)
        workManager.enqueueUniquePeriodicWork(
            RuleCheckWorker.UNIQUE_PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            RuleCheckWorker.periodicRequest(),
        )
        workManager.enqueueUniqueWork(
            FitnessHistoryImportWorker.UNIQUE_NAME,
            ExistingWorkPolicy.KEEP,
            FitnessHistoryImportWorker.request(),
        )
        val prefs = app.getSharedPreferences(WorkInitializer.PREFS, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(RuleCheckScheduler.KEY_NEEDED, true).commit()

        WorkManagerScheduleCanceller(app, dispatcher).cancelAll()

        listOf(
            UsageIngestionWorker.UNIQUE_PERIODIC,
            FitnessSyncWorker.UNIQUE_PERIODIC,
            AutoBackupWorker.UNIQUE_PERIODIC,
            RuleCheckWorker.UNIQUE_PERIODIC,
            RuleCheckWorker.UNIQUE_PREDICTED,
            FitnessHistoryImportWorker.UNIQUE_NAME,
        ).forEach { name ->
            val states = workManager.getWorkInfosForUniqueWork(name).get().map { it.state }
            assertThat(states.filterNot { it == WorkInfo.State.CANCELLED }).isEmpty()
        }
        assertThat(prefs.all).isEmpty()
        assertThat(initializer.scheduleIfChanged()).isTrue()
    }
}
