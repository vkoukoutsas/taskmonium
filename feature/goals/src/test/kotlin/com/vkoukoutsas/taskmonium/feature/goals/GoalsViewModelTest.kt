package com.vkoukoutsas.taskmonium.feature.goals

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.domain.EvaluateCustomGoalsUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateFitnessRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateUsageRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.FinalizeRuleResultsUseCase
import com.vkoukoutsas.taskmonium.core.domain.LogCustomGoalUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveGoalHistoryUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.domain.RuleTargetInfo
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAchievementRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestRuleResultRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

class GoalsViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 11, 30) // a Monday
    private val usage = TestUsageRepository()
    private val apps = TestAppRepository()
    private val categories = TestCategoryRepository()
    private val rules = TestUsageRuleRepository()
    private val fitness = TestFitnessRepository()
    private val entries = TestGoalEntryRepository()
    private val userData = TestUserDataRepository()
    private val time = object : TimeSource {
        override fun nowMillis() = at(15)
        override fun zone(): ZoneId = this@GoalsViewModelTest.zone
    }

    private val tracked = listOf(
        TrackedApp("duo", "Duolingo", categoryId = LEARNING),
        TrackedApp("yt", "YouTube", categoryId = FUN),
    )

    @Before
    fun setUp() {
        apps.setApps(tracked)
        usage.setApps(tracked)
        usage.setLastRefreshedAt(at(14, 30))
        categories.setCategories(
            listOf(Category(LEARNING, "German learning", 0xFF43A047), Category(FUN, "Entertainment", 0xFFD81B60)),
        )
        usage.setSessions(
            listOf(
                UsageSession("duo", at(8), at(8, 40), today),
                UsageSession("yt", at(9), at(9, 55), today),
            ),
        )
    }

    private fun at(hour: Int, minute: Int = 0) = today.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private val achievements = TestAchievementRepository()
    private val results = TestRuleResultRepository()

    private fun viewModel() = GoalsViewModel(
        usage,
        ObserveRuleProgressUseCase(
            EvaluateUsageRulesUseCase(usage, rules, TestUserDataRepository(), TestTrackingPolicyRepository()),
            EvaluateFitnessRulesUseCase(fitness, rules, TestUserDataRepository()),
            EvaluateCustomGoalsUseCase(entries, rules, TestUserDataRepository()),
            apps,
            categories,
            TestRuleResultRepository(),
        ),
        ObserveClockUseCase(usage, time),
        fitness,
        rules,
        LogCustomGoalUseCase(entries, rules, userData, time),
        entries,
        userData,
        FinalizeRuleResultsUseCase(
            EvaluateUsageRulesUseCase(usage, rules, userData, TestTrackingPolicyRepository()),
            EvaluateFitnessRulesUseCase(fitness, rules, userData),
            EvaluateCustomGoalsUseCase(entries, rules, userData),
            usage,
            fitness,
            results,
            time,
        ),
        achievements,
        ObserveGoalHistoryUseCase(results),
    )

    @Test
    fun `the user's order drives the list, the ring and the tiles across areas`() = runTest {
        val learning = rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(LEARNING), RuleType.MIN_GOAL, 120))
        val steps = rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 8000))
        val duo = rules.saveRule(UsageRule(0, RuleTarget.App("duo"), RuleType.MIN_GOAL, 5))
        val entertainment = rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(FUN), RuleType.LIMIT, 60))

        val vm = viewModel()
        vm.uiState.test {
            val before = awaitItem() as GoalsUiState.Success
            assertThat(before.hasUserOrder).isFalse()
            assertThat(before.hero?.rule?.id).isEqualTo(learning)

            vm.onEvent(GoalsEvent.SetReordering(true))
            assertThat((awaitItem() as GoalsUiState.Success).reordering).isTrue()
            vm.onEvent(GoalsEvent.SaveOrder(listOf(duo, learning, entertainment)))
            val after = awaitItem() as GoalsUiState.Success
            assertThat(after.items.map { it.rule.id }).containsExactly(duo, learning, entertainment, steps).inOrder()
            assertThat(after.hasUserOrder).isTrue()
            assertThat(after.hero?.rule?.id).isEqualTo(duo)
            // The user's order wins over urgency: the near-limit tile no longer jumps ahead.
            assertThat(after.tiles.map { it.rule.id }).containsExactly(learning, entertainment, steps).inOrder()
            // A goal left out of the saved list keeps its place after the others.
            assertThat(rules.observeRuleOrder().first())
                .containsExactly("uid-$duo", "uid-$learning", "uid-$entertainment", "uid-$steps").inOrder()
        }
    }

    @Test
    fun `rules missing from the saved order come last in creation order`() {
        fun item(id: Long) = RuleProgressItem(
            RuleProgress(
                UsageRule(id, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60, uid = "u$id"),
                0,
                RuleStatus.ON_TRACK,
            ),
            RuleTargetInfo("r$id"),
        )
        val ordered = applyUserOrder(listOf(item(1), item(2), item(3), item(4)), listOf("u3", "gone", "u1"))
        assertThat(ordered.map { it.rule.id }).containsExactly(3L, 1L, 2L, 4L).inOrder()
    }

    @Test
    fun `running goals are tiles and the others are in the not today and paused group, with names`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(LEARNING), RuleType.MIN_GOAL, 120))
        rules.saveRule(UsageRule(0, RuleTarget.App("duo"), RuleType.MIN_GOAL, 5))
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(FUN), RuleType.LIMIT, 60))
        rules.saveRule(
            UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60, activeDays = setOf(DayOfWeek.SUNDAY)),
        )
        rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 10, enabled = false))

        viewModel().uiState.test {
            val state = awaitItem() as GoalsUiState.Success
            val status = state.items.associate { it.target.name to it.progress.status }
            assertThat(status).containsExactly(
                "German learning", RuleStatus.ON_TRACK,
                "Duolingo", RuleStatus.REACHED,
                "Entertainment", RuleStatus.WARNING, // 55 of 60
                "All screen time", RuleStatus.NOT_ACTIVE_TODAY,
                "YouTube", RuleStatus.PAUSED,
            )
            assertThat(state.hero?.target?.name).isEqualTo("German learning")
            assertThat(state.inactive.map { it.target.name }).containsExactly("All screen time", "YouTube").inOrder()
            assertThat(state.isStale).isFalse()
            assertThat(state.hasUsageAccess).isTrue()
        }
    }

    @Test
    fun `the first running rule gets the ring and the other tiles are sorted by urgency`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 10, enabled = false))
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(LEARNING), RuleType.MIN_GOAL, 120))
        rules.saveRule(UsageRule(0, RuleTarget.App("duo"), RuleType.MIN_GOAL, 5))
        rules.saveRule(
            UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60, activeDays = setOf(DayOfWeek.SUNDAY)),
        )
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(FUN), RuleType.LIMIT, 60))

        viewModel().uiState.test {
            val state = awaitItem() as GoalsUiState.Success
            // The paused YouTube limit is older but not running, so the ring goes to German learning.
            assertThat(state.hero?.target?.name).isEqualTo("German learning")
            assertThat(state.tiles.map { it.target.name }).containsExactly("Entertainment", "Duolingo").inOrder()
            assertThat(state.inactive.map { it.target.name }).containsExactly("YouTube", "All screen time").inOrder()
        }
    }

    @Test
    fun `tile order puts over and near limits first, then goals in progress, limits on track, reached, inactive`() {
        fun item(id: Long, type: RuleType, status: RuleStatus) = RuleProgressItem(
            RuleProgress(UsageRule(id, RuleTarget.TotalScreenTime, type, 60), 0, status),
            RuleTargetInfo("r$id"),
        )
        val items = listOf(
            item(1, RuleType.MIN_GOAL, RuleStatus.PAUSED),
            item(2, RuleType.MIN_GOAL, RuleStatus.REACHED),
            item(3, RuleType.LIMIT, RuleStatus.ON_TRACK),
            item(4, RuleType.MIN_GOAL, RuleStatus.ON_TRACK),
            item(5, RuleType.LIMIT, RuleStatus.NOT_ACTIVE_TODAY),
            item(6, RuleType.LIMIT, RuleStatus.WARNING),
            item(7, RuleType.MAX_GOAL, RuleStatus.EXCEEDED),
            item(8, RuleType.MIN_GOAL, RuleStatus.ON_TRACK),
        )
        assertThat(tileOrder(items).map { it.rule.id }).containsExactly(7L, 6L, 4L, 8L, 3L, 2L, 5L, 1L).inOrder()
    }

    @Test
    fun `without usage access progress is marked unmeasured, not zero`() = runTest {
        usage.usageAccess = false
        rules.saveRule(UsageRule(0, RuleTarget.App("duo"), RuleType.MIN_GOAL, 5))
        viewModel().uiState.test {
            assertThat((awaitItem() as GoalsUiState.Success).hasUsageAccess).isFalse()
        }
    }

    @Test
    fun `no refresh for over two hours is stale, and resume refreshes`() = runTest {
        usage.setLastRefreshedAt(at(12))
        val vm = viewModel()
        vm.uiState.test {
            assertThat((awaitItem() as GoalsUiState.Success).isStale).isTrue()
            vm.onEvent(GoalsEvent.Resumed)
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(usage.refreshCount).isEqualTo(1)
    }

    @Test
    fun `a new rule appears without reopening the tab`() = runTest {
        viewModel().uiState.test {
            assertThat((awaitItem() as GoalsUiState.Success).items).isEmpty()
            rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(FUN), RuleType.LIMIT, 60))
            assertThat((awaitItem() as GoalsUiState.Success).items).hasSize(1)
        }
    }

    @Test
    fun `screen time and fitness goals are one list, and measured per area`() = runTest {
        usage.usageAccess = false
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(LEARNING), RuleType.MIN_GOAL, 120))
        rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 8000))
        fitness.setHours(listOf(FitnessHour(FitnessMetric.STEPS, at(9), 3000.0)))

        viewModel().uiState.test {
            val state = awaitItem() as GoalsUiState.Success
            assertThat(state.items.map { it.target.name }).containsExactly("German learning", "Steps").inOrder()
            assertThat(state.items.last().progress.used).isEqualTo(3000)
            assertThat(state.has(TrackingDomain.FITNESS)).isTrue()
            assertThat(state.measured(TrackingDomain.SCREEN_TIME)).isFalse()
            assertThat(state.measured(TrackingDomain.FITNESS)).isTrue()
        }
    }

    @Test
    fun `with fitness off its goals and examples are hidden`() = runTest {
        fitness.updateStatus { it.copy(enabled = false) }
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(LEARNING), RuleType.MIN_GOAL, 120))
        rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 8000))
        viewModel().uiState.test {
            val state = awaitItem() as GoalsUiState.Success
            assertThat(state.domains).containsExactly(TrackingDomain.SCREEN_TIME, TrackingDomain.CUSTOM).inOrder()
            assertThat(state.items.map { it.target.name }).containsExactly("German learning")
            assertThat(GoalTemplate.shownFor(state.domains).map { it.domain }).doesNotContain(TrackingDomain.FITNESS)
        }
    }
    private companion object {
        const val LEARNING = 2L
        const val FUN = 3L
    }
}
