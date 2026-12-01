package com.vkoukoutsas.taskmonium.feature.goals

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.domain.EvaluateCustomGoalsUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateFitnessRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateUsageRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.LogCustomGoalUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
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
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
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

    private fun viewModel(handle: SavedStateHandle = SavedStateHandle()) = GoalsViewModel(
        usage,
        ObserveRuleProgressUseCase(
            EvaluateUsageRulesUseCase(usage, rules, TestUserDataRepository()),
            EvaluateFitnessRulesUseCase(fitness, rules, TestUserDataRepository()),
            EvaluateCustomGoalsUseCase(entries, rules, TestUserDataRepository()),
            apps,
            categories,
        ),
        ObserveClockUseCase(usage, time),
        fitness,
        rules,
        LogCustomGoalUseCase(entries, rules, userData, time),
        entries,
        userData,
        handle,
    )

    @Test
    fun `the user's order drives the list, the ring and the tiles, and keeps the other tab's order`() = runTest {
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
            assertThat(after.items.map { it.rule.id }).containsExactly(duo, learning, entertainment).inOrder()
            assertThat(after.hasUserOrder).isTrue()
            assertThat(after.hero?.rule?.id).isEqualTo(duo)
            // The user's order wins over urgency: the near-limit tile no longer jumps ahead.
            assertThat(after.tiles.map { it.rule.id }).containsExactly(learning, entertainment).inOrder()
            assertThat(after.goals.map { it.rule.id }).containsExactly(duo, learning).inOrder()
            // The fitness tab keeps its place after this tab's rules.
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
    fun `groups today's rules into limits, goals, not today and paused, with names and a summary`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(LEARNING), RuleType.MIN_GOAL, 120))
        rules.saveRule(UsageRule(0, RuleTarget.App("duo"), RuleType.MIN_GOAL, 5))
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(FUN), RuleType.LIMIT, 60))
        rules.saveRule(
            UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60, activeDays = setOf(DayOfWeek.SUNDAY)),
        )
        rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 10, enabled = false))

        viewModel().uiState.test {
            val state = awaitItem() as GoalsUiState.Success
            assertThat(state.goals.map { it.target.name }).containsExactly("German learning", "Duolingo").inOrder()
            assertThat(state.goals.map { it.progress.status })
                .containsExactly(RuleStatus.ON_TRACK, RuleStatus.REACHED).inOrder()
            assertThat(state.limits.single().target.name).isEqualTo("Entertainment")
            assertThat(state.limits.single().progress.status).isEqualTo(RuleStatus.WARNING) // 55 of 60
            assertThat(state.notToday.single().target.name).isEqualTo("All screen time")
            assertThat(state.paused.single().target.name).isEqualTo("YouTube")
            assertThat(state.limitsRespected).isEqualTo(1)
            assertThat(state.goalsReached).isEqualTo(1)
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
            assertThat(state.tiles.map { it.target.name })
                .containsExactly("Entertainment", "Duolingo", "All screen time", "YouTube").inOrder()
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
            assertThat((awaitItem() as GoalsUiState.Success).limits).hasSize(1)
        }
    }

    @Test
    fun `goals are split into screen time and fitness, and the route picks the tab`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(LEARNING), RuleType.MIN_GOAL, 120))
        rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 8000))
        fitness.setHours(listOf(FitnessHour(FitnessMetric.STEPS, at(9), 3000.0)))

        val vm = viewModel()
        vm.uiState.test {
            val screen = awaitItem() as GoalsUiState.Success
            assertThat(screen.domain).isEqualTo(TrackingDomain.SCREEN_TIME)
            assertThat(screen.showsDomainTabs).isTrue()
            assertThat(screen.goals.map { it.target.name }).containsExactly("German learning")

            vm.onEvent(GoalsEvent.SelectDomain(TrackingDomain.FITNESS))
            val fit = awaitItem() as GoalsUiState.Success
            assertThat(fit.goals.map { it.target.name }).containsExactly("Steps")
            assertThat(fit.goals.single().progress.used).isEqualTo(3000)
            assertThat(fit.limits).isEmpty()
        }
        val fromNotification = viewModel(SavedStateHandle(mapOf("domain" to "FITNESS")))
        fromNotification.uiState.test {
            assertThat((awaitItem() as GoalsUiState.Success).domain).isEqualTo(TrackingDomain.FITNESS)
        }
    }

    @Test
    fun `with fitness off there are only the Screen time and Personal tabs`() = runTest {
        fitness.updateStatus { it.copy(enabled = false) }
        viewModel(SavedStateHandle(mapOf("domain" to "FITNESS"))).uiState.test {
            val state = awaitItem() as GoalsUiState.Success
            assertThat(state.domains).containsExactly(TrackingDomain.SCREEN_TIME, TrackingDomain.CUSTOM).inOrder()
            assertThat(state.domain).isEqualTo(TrackingDomain.SCREEN_TIME)
        }
    }

    private companion object {
        const val LEARNING = 2L
        const val FUN = 3L
    }
}
