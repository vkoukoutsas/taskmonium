package com.vkoukoutsas.taskmonium.feature.fitness

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.domain.EvaluateCustomGoalsUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateFitnessRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateUsageRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.GetFitnessSummaryUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.RefreshCoordinator
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.ActivitySession
import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestRuleResultRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** FIT-08: the Fitness tab's state for a period, its views, goals and connection states. */
class FitnessViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 2) // a Wednesday
    private val fitness = TestFitnessRepository()
    private val rules = TestUsageRuleRepository()
    private val usage = TestUsageRepository()
    private val userData = TestUserDataRepository()
    private val time = object : TimeSource {
        override fun nowMillis() = at(today, 15)
        override fun zone(): ZoneId = this@FitnessViewModelTest.zone
    }

    private fun at(day: LocalDate, hour: Int, minute: Int = 0) =
        day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun viewModel(handle: SavedStateHandle = SavedStateHandle()) = FitnessViewModel(
        handle,
        fitness,
        userData,
        GetFitnessSummaryUseCase(fitness),
        ObserveRuleProgressUseCase(
            EvaluateUsageRulesUseCase(usage, rules, userData, TestTrackingPolicyRepository()),
            EvaluateFitnessRulesUseCase(fitness, rules, userData),
            EvaluateCustomGoalsUseCase(TestGoalEntryRepository(), rules, TestUserDataRepository()),
            TestAppRepository(),
            TestCategoryRepository(),
            TestRuleResultRepository(),
        ),
        ObserveClockUseCase(usage, time),
        time,
        RefreshCoordinator(usage, fitness, time),
    )

    @Before
    fun setUp() {
        val monday = today.minusDays(2)
        fitness.setHours(
            listOf(
                FitnessHour(FitnessMetric.STEPS, at(monday, 9), 6000.0),
                FitnessHour(FitnessMetric.STEPS, at(today, 8), 3000.0),
                FitnessHour(FitnessMetric.STEPS, at(today, 12), 1210.0),
            ),
        )
        fitness.setSessions(
            listOf(
                ActivitySession("walk", at(today, 7), at(today, 7, 42), ActivityType.WALKING, null, "fit", 42 * MIN),
                ActivitySession("ride", at(monday, 17), at(monday, 18), ActivityType.BIKING, null, "watch", 60 * MIN),
            ),
        )
    }

    @Test
    fun `today shows the day's steps, hourly bars and the fitness goals only`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 8000))
        rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60))
        viewModel().uiState.test {
            val state = awaitItem() as FitnessUiState.Success
            assertThat(state.period.kind).isEqualTo(PeriodKind.DAY)
            assertThat(state.summary.steps).isEqualTo(4210)
            assertThat(state.summary.buckets).hasSize(24)
            assertThat(state.summary.buckets.first { it.steps != null }.steps).isEqualTo(3000)
            assertThat(state.goals.map { it.target.name }).containsExactly("Steps")
            assertThat(state.summary.activities.map { it.primary.id }).containsExactly("walk")
            assertThat(state.activities).isEmpty() // FIT-20: today's walk isn't listed in the tab
            assertThat(state.showsConnect).isFalse()
        }
    }

    /** FIT-19: a hidden ride leaves the list, totals and goals but stays listed as hidden for the period. */
    @Test
    fun `a hidden ride moves to the hidden list and leaves the totals`() = runTest {
        fitness.setHidden("ride", hidden = true)
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.onEvent(FitnessEvent.SelectKind(PeriodKind.WEEK))
            val state = awaitItem() as FitnessUiState.Success
            assertThat(state.activities).isEmpty()
            assertThat(state.summary.activities.map { it.primary.id }).containsExactly("walk")
            assertThat(state.hiddenActivities.map { it.id }).containsExactly("ride")
            assertThat(state.hiddenActivities).hasSize(1)
            fitness.setHidden("ride", hidden = false)
            val shown = expectMostRecentItem() as FitnessUiState.Success
            assertThat(shown.activities.map { it.primary.id }).containsExactly("ride")
            assertThat(shown.hiddenActivities).isEmpty()
        }
    }

    /** FIT-20 (W1, W2): the tab shows steps and rides only; walks are kept and walking goals still count them. */
    @Test
    fun `the tab shows steps and rides only, and a walking goal still counts walks`() = runTest {
        val walks = RuleTarget.Fitness(RuleMetric.ACTIVITY_MINUTES, ActivityGroup.WALKING_HIKING)
        rules.saveRule(UsageRule(0, walks, RuleType.MIN_GOAL, 30))
        val vm = viewModel(SavedStateHandle(mapOf("fitness_view" to "WALKING_HIKING")))
        vm.uiState.test {
            awaitItem()
            vm.onEvent(FitnessEvent.SelectKind(PeriodKind.WEEK))
            val state = awaitItem() as FitnessUiState.Success
            assertThat(FitnessView.entries).containsExactly(FitnessView.STEPS, FitnessView.CYCLING)
            assertThat(state.view).isEqualTo(FitnessView.STEPS) // a saved walking view falls back to steps
            assertThat(state.activities.map { it.primary.id }).containsExactly("ride")
            assertThat(state.summary.activities.map { it.primary.id }).containsExactly("walk", "ride")
            val walking = state.goals.single()
            assertThat(walking.target.name).isEqualTo("Walking & hiking")
            assertThat(walking.progress.used).isEqualTo(42 * MIN)
        }
    }

    @Test
    fun `the week has daily bars, an average and the cycling view`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.onEvent(FitnessEvent.SelectKind(PeriodKind.WEEK))
            var state = awaitItem() as FitnessUiState.Success
            assertThat(state.summary.buckets).hasSize(7)
            assertThat(state.summary.steps).isEqualTo(10_210)
            assertThat(state.summary.stepsDailyAverage).isEqualTo(10_210L / 3) // Mon..Wed elapsed since the first data
            vm.onEvent(FitnessEvent.SelectView(FitnessView.CYCLING))
            state = awaitItem() as FitnessUiState.Success
            assertThat(state.view).isEqualTo(FitnessView.CYCLING)
            assertThat(state.summary.groups.getValue(ActivityGroup.CYCLING).sessions).isEqualTo(1)
            assertThat(state.summary.groups.getValue(ActivityGroup.CYCLING).activeMillis).isEqualTo(60 * MIN)
        }
    }

    @Test
    fun `not connected shows imported data, or the connect explainer when there is none`() = runTest {
        fitness.updateStatus { it.copy(permissions = HealthPermissionState.NONE) }
        viewModel().uiState.test {
            val withData = awaitItem() as FitnessUiState.Success
            assertThat(withData.status.connected).isFalse()
            assertThat(withData.showsConnect).isFalse() // imported data stays visible after a disconnect
        }
        fitness.setHours(emptyList())
        fitness.setSessions(emptyList())
        viewModel().uiState.test {
            assertThat((awaitItem() as FitnessUiState.Success).showsConnect).isTrue()
        }
    }

    @Test
    fun `resume re-reads the connection, catches up and starts the import if needed`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.onEvent(FitnessEvent.Resumed)
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(fitness.syncCount).isEqualTo(1)
        assertThat(fitness.importRequests).isEqualTo(1)
    }

    private companion object {
        const val MIN = 60_000L
    }
}
