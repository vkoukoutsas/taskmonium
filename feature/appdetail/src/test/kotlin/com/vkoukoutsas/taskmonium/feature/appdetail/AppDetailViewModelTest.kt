package com.vkoukoutsas.taskmonium.feature.appdetail

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.domain.EvaluateCustomGoalsUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateFitnessRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateUsageRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.GetPeriodUsageUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.domain.RefreshCoordinator
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingMode
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.data.TestData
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
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AppDetailViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val today = TestData.today
    private val zone = ZoneId.of("UTC")
    private val usage = TestUsageRepository()
    private val apps = TestAppRepository()
    private val prefs = TestUserDataRepository()
    private val categories = TestCategoryRepository(onDelete = apps::clearCategory)
    private val rules = TestUsageRuleRepository()
    private val pkg = "com.example.chat"
    private val policies = TestTrackingPolicyRepository()
    private val time = object : TimeSource {
        var now = today.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
        override fun nowMillis() = now
        override fun zone(): ZoneId = this@AppDetailViewModelTest.zone
    }

    private fun viewModel(selection: PeriodSelection = PeriodSelection(PeriodKind.DAY, today)) = AppDetailViewModel(
        SavedStateHandle(mapOf("packageName" to pkg, "period" to selection.encode())),
        usage,
        apps,
        categories,
        prefs,
        GetPeriodUsageUseCase(usage, time, TestTrackingPolicyRepository()),
        ObserveRuleProgressUseCase(
            EvaluateUsageRulesUseCase(usage, rules, TestUserDataRepository(), TestTrackingPolicyRepository()),
            EvaluateFitnessRulesUseCase(TestFitnessRepository(), rules, TestUserDataRepository()),
            EvaluateCustomGoalsUseCase(TestGoalEntryRepository(), rules, TestUserDataRepository()),
            apps,
            categories,
            TestRuleResultRepository(),
        ),
        ObserveClockUseCase(usage, time),
        time,
        policies,
        RefreshCoordinator(usage, TestFitnessRepository(), time),
    )

    private fun at(day: LocalDate, hour: Int, minute: Int = 0) =
        day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `shows sessions and totals for the day it was opened on`() = runTest {
        apps.setApps(listOf(TestData.app(pkg, "Chat")))
        usage.setSessions(
            listOf(
                UsageSession(pkg, at(today, 9), at(today, 9, 1), today),
                UsageSession(pkg, at(today, 10), at(today, 10, 3), today),
                UsageSession("other", at(today, 11), at(today, 12), today),
            ),
        )
        viewModel().uiState.test {
            val state = awaitItem() as AppDetailUiState.Success
            assertThat(state.app.label).isEqualTo("Chat")
            assertThat(state.period).isEqualTo(UsagePeriod.Day(today))
            assertThat(state.showsSessions).isTrue()
            assertThat(state.sessions).hasSize(2)
            assertThat(state.totalMillis).isEqualTo(4 * 60_000L)
            assertThat(state.longestSessionMillis).isEqualTo(3 * 60_000L)
            assertThat(state.usage.buckets).hasSize(24)
        }
    }

    @Test
    fun `opens on the range passed by the usage screen`() = runTest {
        val week48 = UsagePeriod.Week.containing(LocalDate.of(2026, 11, 24))
        viewModel(PeriodSelection(PeriodKind.WEEK, week48.firstDay)).uiState.test {
            val state = awaitItem() as AppDetailUiState.Success
            assertThat(state.period).isEqualTo(week48)
            assertThat(state.showsSessions).isFalse()
            assertThat(state.usage.buckets).hasSize(7)
        }
    }

    @Test
    fun `selector switches this app's range`() = runTest {
        usage.setFirstDay(LocalDate.of(2026, 1, 1))
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.onEvent(AppDetailEvent.SelectKind(PeriodKind.YEAR))
            val year = awaitItem() as AppDetailUiState.Success
            assertThat(year.period).isEqualTo(UsagePeriod.Year(2026))
            assertThat(year.usage.buckets).hasSize(12)
            assertThat(year.canGoBack).isFalse()
            assertThat(year.canGoForward).isFalse()
        }
    }

    @Test
    fun `unknown app falls back to package name`() = runTest {
        viewModel().uiState.test {
            assertThat((awaitItem() as AppDetailUiState.Success).app.label).isEqualTo(pkg)
        }
    }

    // ---- RANGE-13 ----

    @Test
    fun `a rolling App Detail advances on resume and lists the new session with the chart`() = runTest {
        usage.setSessions(listOf(UsageSession(pkg, at(today, 14), at(today, 14, 10), today)))
        val vm = viewModel(PeriodSelection(PeriodKind.LAST_24H))
        vm.uiState.test {
            val before = awaitItem() as AppDetailUiState.Success
            assertThat(before.sessions).hasSize(1)

            time.now = at(today, 17) // two hours later; a new session was ingested meanwhile
            usage.setSessions(
                listOf(
                    UsageSession(pkg, at(today, 14), at(today, 14, 10), today),
                    UsageSession(pkg, at(today, 16), at(today, 16, 20), today),
                ),
            )
            vm.onEvent(AppDetailEvent.Resumed)

            var after = awaitItem() as AppDetailUiState.Success
            while (after.usage.range.toMillis != at(today, 17)) after = awaitItem() as AppDetailUiState.Success
            assertThat(after.sessions).hasSize(2)
            assertThat(after.totalMillis).isEqualTo(30 * 60_000L)
            assertThat(after.usage.buckets.sumOf { it.foregroundMillis }).isEqualTo(30 * 60_000L) // chart = list
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(usage.refreshCount).isEqualTo(1) // resume also pulls new events
    }

    @Test
    fun `a historic selection stays put on resume and after recreation`() = runTest {
        val week48 = UsagePeriod.Week.containing(LocalDate.of(2026, 11, 24))
        val selection = PeriodSelection(PeriodKind.WEEK, week48.firstDay)
        val vm = viewModel(selection)
        vm.uiState.test {
            assertThat((awaitItem() as AppDetailUiState.Success).period).isEqualTo(week48)
            time.now = at(today.plusDays(1), 9)
            vm.onEvent(AppDetailEvent.Resumed)
            val after = awaitItem() as AppDetailUiState.Success
            assertThat(after.period).isEqualTo(week48)
            assertThat(after.today).isEqualTo(today.plusDays(1))
            cancelAndIgnoreRemainingEvents()
        }
        viewModel(selection).uiState.test {
            // process death: same saved selection
            assertThat((awaitItem() as AppDetailUiState.Success).period).isEqualTo(week48)
        }
    }

    @Test
    fun `DNT-03 stopping tracking converts the app and then leaves, track again resumes`() = runTest {
        val vm = viewModel()
        vm.trackingMode.test {
            assertThat(awaitItem()).isNull()
            vm.onEvent(AppDetailEvent.StopTracking(keepTotals = true))
            assertThat(awaitItem()).isEqualTo(TrackingMode.DAILY_TOTALS)
            assertThat(vm.stopTracking.value).isEqualTo(StopTrackingState.DONE)
            vm.onEvent(AppDetailEvent.TrackAgain)
            assertThat(awaitItem()).isEqualTo(TrackingMode.TRACKED)
        }
    }

    @Test
    fun `DNT-03 a failed conversion changes nothing and says so once`() = runTest {
        policies.failure = IllegalStateException("disk full")
        val vm = viewModel()
        vm.onEvent(AppDetailEvent.StopTracking(keepTotals = false))
        assertThat(vm.stopTracking.value).isEqualTo(StopTrackingState.FAILED)
        assertThat(policies.policies.value).isEmpty()
        vm.onStopFailureShown()
        assertThat(vm.stopTracking.value).isEqualTo(StopTrackingState.IDLE)
    }

    @Test
    fun `hiding the app updates the repository`() = runTest {
        apps.setApps(listOf(TestData.app(pkg, "Chat")))
        val vm = viewModel()
        vm.uiState.test {
            assertThat((awaitItem() as AppDetailUiState.Success).app.isExcluded).isFalse()
            vm.onEvent(AppDetailEvent.SetHidden(true))
            assertThat((awaitItem() as AppDetailUiState.Success).app.isExcluded).isTrue()
        }
    }

    // ---- DET-03 ----

    @Test
    fun `assigning, clearing and creating a category from App Detail`() = runTest {
        apps.setApps(listOf(TestData.app(pkg, "Chat")))
        categories.setCategories(listOf(Category(1, "Social", 0xFF1E88E5)))
        val vm = viewModel()
        vm.uiState.test {
            assertThat((awaitItem() as AppDetailUiState.Success).category).isNull()

            vm.onEvent(AppDetailEvent.SetCategory(1))
            assertThat((awaitItem() as AppDetailUiState.Success).category?.name).isEqualTo("Social")

            vm.onEvent(AppDetailEvent.SetCategory(null))
            assertThat((awaitItem() as AppDetailUiState.Success).category).isNull()

            vm.onEvent(AppDetailEvent.CreateCategory("Chat apps", 0xFF43A047))
            var state = awaitItem() as AppDetailUiState.Success
            while (state.category == null) state = awaitItem() as AppDetailUiState.Success
            assertThat(state.category?.name).isEqualTo("Chat apps")
            assertThat(state.categories.map { it.name }).containsExactly("Social", "Chat apps").inOrder()
        }
    }

    @Test
    fun `deleting the app's category shows it as uncategorized`() = runTest {
        apps.setApps(listOf(TestData.app(pkg, "Chat", categoryId = 1)))
        categories.setCategories(listOf(Category(1, "Social", 0xFF1E88E5)))
        viewModel().uiState.test {
            assertThat((awaitItem() as AppDetailUiState.Success).category?.name).isEqualTo("Social")
            categories.deleteCategory(1)
            var state = awaitItem() as AppDetailUiState.Success
            while (state.categories.isNotEmpty() || state.app.categoryId != null) {
                state = awaitItem() as AppDetailUiState.Success
            }
            assertThat(state.category).isNull()
        }
    }

    // ---- DET-05 ----

    @Test
    fun `lists the app's own, its category's and total rules for today, with the nearest limit`() = runTest {
        apps.setApps(listOf(TestData.app(pkg, "Chat", categoryId = 1), TestData.app("other", "Other")))
        usage.setApps(listOf(TestData.app(pkg, "Chat", categoryId = 1), TestData.app("other", "Other")))
        categories.setCategories(listOf(Category(1, "Social", 0xFF1E88E5)))
        usage.setSessions(
            listOf(
                UsageSession(pkg, at(today, 9), at(today, 9, 15), today),
                UsageSession("other", at(today, 10), at(today, 10, 30), today),
            ),
        )
        rules.saveRule(UsageRule(0, RuleTarget.App(pkg), RuleType.LIMIT, 20)) // 15 of 20: 5 min left
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(1), RuleType.LIMIT, 60)) // 15 of 60
        rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 50)) // 45 of 50: 5 min left too
        rules.saveRule(UsageRule(0, RuleTarget.App("other"), RuleType.LIMIT, 10)) // not this app
        viewModel(PeriodSelection(PeriodKind.MONTH)).uiState.test {
            val state = awaitItem() as AppDetailUiState.Success
            assertThat(state.rules.map { it.target.name })
                .containsExactly("Chat", "Social", "All screen time").inOrder()
            assertThat(state.rules.map { it.progress.used })
                .containsExactly(15 * 60_000L, 15 * 60_000L, 45 * 60_000L).inOrder()
            assertThat(state.nearestLimit?.target?.name).isEqualTo("Chat")
        }
    }
}
