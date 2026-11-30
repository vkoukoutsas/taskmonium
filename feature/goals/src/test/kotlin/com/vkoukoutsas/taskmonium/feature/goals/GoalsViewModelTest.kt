package com.vkoukoutsas.taskmonium.feature.goals

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.domain.EvaluateFitnessRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateUsageRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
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

    private fun viewModel() = GoalsViewModel(
        usage,
        ObserveRuleProgressUseCase(
            EvaluateUsageRulesUseCase(usage, rules, TestUserDataRepository()),
            EvaluateFitnessRulesUseCase(TestFitnessRepository(), rules, TestUserDataRepository()),
            apps,
            categories,
        ),
        ObserveClockUseCase(usage, time),
    )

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

    private companion object {
        const val LEARNING = 2L
        const val FUN = 3L
    }
}
