package com.vkoukoutsas.taskmonium.core.work.workers

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.ListenableWorker.Result
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.domain.EvaluateCustomGoalsUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateFitnessRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateUsageRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.FinalizeRuleResultsUseCase
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAchievementRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestDiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestRuleResultRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import com.vkoukoutsas.taskmonium.core.work.notifications.AchievementCelebrator
import com.vkoukoutsas.taskmonium.core.work.notifications.AchievementNotifier
import com.vkoukoutsas.taskmonium.core.work.notifications.RuleNotifier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** ARCH-12: what the hourly workers tell WorkManager for each outcome (success, retry with backoff, give up). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkerResultTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val usage = TestUsageRepository()
    private val fitness = TestFitnessRepository()
    private val userData = TestUserDataRepository()
    private val diagnostics = TestDiagnosticsRepository()
    private val rules = TestUsageRuleRepository()
    private val results = TestRuleResultRepository()
    private val time = object : TimeSource {
        override fun nowMillis() = TODAY.atTime(9, 0).atZone(zone()).toInstant().toEpochMilli()
        override fun zone(): ZoneId = ZoneId.of("Europe/Berlin")
    }
    private val achievements = TestAchievementRepository()
    private var cleanups = 0
    private val finalize = FinalizeRuleResultsUseCase(
        EvaluateUsageRulesUseCase(usage, rules, userData, TestTrackingPolicyRepository()),
        EvaluateFitnessRulesUseCase(fitness, rules, userData),
        EvaluateCustomGoalsUseCase(TestGoalEntryRepository(), rules, userData),
        usage,
        fitness,
        results,
        time,
    )

    private val factory = object : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker? = when (workerClassName) {
            UsageIngestionWorker::class.java.name -> UsageIngestionWorker(
                appContext,
                workerParameters,
                usage,
                diagnostics,
                finalize,
                AchievementCelebrator(achievements, AchievementNotifier(appContext, RuleNotifier(appContext))),
                { cleanups++ },
            )

            FitnessSyncWorker::class.java.name -> FitnessSyncWorker(
                appContext,
                workerParameters,
                fitness,
                userData,
                diagnostics,
            )

            else -> null
        }
    }

    private suspend inline fun <reified W : ListenableWorker> run(attempt: Int = 0): Result =
        TestListenableWorkerBuilder<W>(context)
            .setWorkerFactory(factory)
            .setRunAttemptCount(attempt)
            .build()
            .startWork()
            .get()

    @Test
    fun `ingestion succeeds when there is new data, nothing new, or no usage access`() = runTest {
        for (result in listOf(IngestResult.Success(3), IngestResult.NothingNew, IngestResult.NoUsageAccess)) {
            usage.refreshResult = result
            assertThat(run<UsageIngestionWorker>()).isEqualTo(Result.success())
        }
        assertThat(usage.refreshCount).isEqualTo(3)
        assertThat(cleanups).isEqualTo(3) // DATA-02: history cleanup after each copy
    }

    @Test
    fun `each usage copy stores the goal windows that became final (GOAL-20)`() = runTest {
        usage.setFirstDay(TODAY.minusDays(4))
        assertThat(run<UsageIngestionWorker>()).isEqualTo(Result.success())
        assertThat(results.finalThroughDay.first()).isEqualTo(TODAY.minusDays(2))
    }

    @Test
    fun `failed ingestion retries, then gives up after three attempts`() = runTest {
        usage.refreshResult = IngestResult.Failed(IllegalStateException("db"))
        assertThat(run<UsageIngestionWorker>(attempt = 0)).isEqualTo(Result.retry())
        assertThat(run<UsageIngestionWorker>(attempt = 2)).isEqualTo(Result.retry())
        assertThat(run<UsageIngestionWorker>(attempt = 3)).isEqualTo(Result.failure())
    }

    @Test
    fun `fitness sync does nothing while fitness is off`() = runTest {
        userData.setFitnessEnabled(false)
        assertThat(run<FitnessSyncWorker>()).isEqualTo(Result.success())
        assertThat(fitness.syncCount).isEqualTo(0)
        assertThat(fitness.importRequests).isEqualTo(0)
    }

    @Test
    fun `fitness sync continues the history import unless it failed`() = runTest {
        fitness.syncResult = FitnessSyncResult.NotConnected
        assertThat(run<FitnessSyncWorker>()).isEqualTo(Result.success())
        assertThat(fitness.importRequests).isEqualTo(1)

        fitness.syncResult = FitnessSyncResult.Failed(IllegalStateException("hc"))
        assertThat(run<FitnessSyncWorker>(attempt = 0)).isEqualTo(Result.retry())
        assertThat(run<FitnessSyncWorker>(attempt = 3)).isEqualTo(Result.failure())
        assertThat(fitness.importRequests).isEqualTo(1)
    }
}

private val TODAY: LocalDate = LocalDate.of(2026, 12, 7)
