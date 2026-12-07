package com.vkoukoutsas.taskmonium.feature.categories

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CategoryDetailViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 11, 30)
    private val usage = TestUsageRepository()
    private val apps = TestAppRepository()
    private val rules = TestUsageRuleRepository()
    private val categories = TestCategoryRepository(onDelete = apps::clearCategory, rules = rules)
    private val time = object : TimeSource {
        override fun nowMillis() = at(today, 15)
        override fun zone(): ZoneId = this@CategoryDetailViewModelTest.zone
    }

    private val social = Category(1, "Social", 0xFF1E88E5)
    private val learning = Category(2, "German learning", 0xFF43A047)
    private val tracked = listOf(
        TrackedApp("duo", "Duolingo", categoryId = 2),
        TrackedApp("babbel", "Babbel", categoryId = 2),
        TrackedApp("insta", "Instagram", categoryId = 1),
        TrackedApp("browser", "Browser"),
        TrackedApp("launcher", "Launcher", isExcluded = true),
    )

    @Before
    fun setUp() {
        categories.setCategories(listOf(social, learning))
        apps.setApps(tracked)
        usage.setApps(tracked)
        usage.setSessions(
            listOf(
                UsageSession("duo", at(today, 8), at(today, 8, 25), today),
                UsageSession("insta", at(today, 9), at(today, 9, 40), today),
                UsageSession("browser", at(today, 10), at(today, 10, 5), today),
            ),
        )
    }

    private fun viewModel(categoryId: Long) = CategoryDetailViewModel(
        SavedStateHandle(mapOf("categoryId" to categoryId, "period" to PeriodSelection(PeriodKind.DAY).encode())),
        usage,
        apps,
        categories,
        rules,
        TestUserDataRepository(),
        ObserveClockUseCase(usage, time),
    )

    private fun at(day: LocalDate, hour: Int, minute: Int = 0) =
        day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `lists every member with its time, unused ones too`() = runTest {
        viewModel(2).uiState.test {
            val state = awaitItem() as CategoryDetailUiState.Success
            assertThat(state.category).isEqualTo(learning)
            assertThat(state.members.map { it.app.label }).containsExactly("Duolingo", "Babbel").inOrder()
            assertThat(state.totalMillis).isEqualTo(25 * MIN)
            // Hidden apps and members are not offered; apps from other categories are, with their category.
            assertThat(state.candidates.map { it.app.label }).containsExactly("Browser", "Instagram").inOrder()
            assertThat(state.candidates.first { it.app.label == "Instagram" }.currentCategory).isEqualTo(social)
        }
    }

    @Test
    fun `bulk add moves apps here and undo puts them back`() = runTest {
        val vm = viewModel(2)
        vm.uiState.test {
            awaitItem()
            vm.onEvent(CategoryDetailEvent.AddApps(setOf("insta", "browser")))
            var state = awaitItem() as CategoryDetailUiState.Success
            while (state.members.size < 4) state = awaitItem() as CategoryDetailUiState.Success
            assertThat(state.members.map { it.app.label }).containsExactly("Instagram", "Duolingo", "Browser", "Babbel")
                .inOrder()

            val message = vm.messages.first()
            assertThat(message.change).isEqualTo(CategoryDetailMessage.Change.Added(2, "German learning"))
            vm.onEvent(message.undo)
            while (state.members.size > 2) state = awaitItem() as CategoryDetailUiState.Success
            cancelAndIgnoreRemainingEvents()
        }
        val after = apps.observeApps().first().associate { it.packageName to it.categoryId }
        assertThat(after["insta"]).isEqualTo(1L)
        assertThat(after["browser"]).isNull()
    }

    @Test
    fun `removing an app makes it uncategorized`() = runTest {
        val vm = viewModel(2)
        vm.uiState.test {
            val state = awaitItem() as CategoryDetailUiState.Success
            vm.onEvent(CategoryDetailEvent.Remove(state.members.first().app))
            assertThat((awaitItem() as CategoryDetailUiState.Success).members.map { it.app.label })
                .containsExactly("Babbel")
            assertThat(vm.messages.first().change)
                .isEqualTo(CategoryDetailMessage.Change.Removed("Duolingo", "German learning"))
        }
        assertThat(apps.observeApp("duo").first()?.categoryId).isNull()
    }

    @Test
    fun `editing renames and recolors`() = runTest {
        val vm = viewModel(2)
        vm.uiState.test {
            awaitItem()
            vm.onEvent(CategoryDetailEvent.Edit("Deutsch", 0xFF00897B))
            val category = (awaitItem() as CategoryDetailUiState.Success).category
            assertThat(category).isEqualTo(learning.copy(name = "Deutsch", colorArgb = 0xFF00897B))
        }
    }

    @Test
    fun `deleting closes the screen and leaves its apps uncategorized`() = runTest {
        val vm = viewModel(2)
        vm.uiState.test {
            awaitItem()
            vm.onEvent(CategoryDetailEvent.Delete())
            var state = awaitItem()
            while (state != CategoryDetailUiState.Deleted) state = awaitItem()
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(apps.observeApps().first().filter { it.categoryId == 2L }).isEmpty()
    }

    @Test
    fun `deleting lists the category's rules and disables them by default, or deletes them`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(2), RuleType.MIN_GOAL, 120))
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(1), RuleType.LIMIT, 60))
        val vm = viewModel(2)
        vm.uiState.test {
            val state = awaitItem() as CategoryDetailUiState.Success
            assertThat(state.rules.map { it.amount }).containsExactly(120)
            vm.onEvent(CategoryDetailEvent.Delete())
            var next = awaitItem()
            while (next != CategoryDetailUiState.Deleted) next = awaitItem()
            cancelAndIgnoreRemainingEvents()
        }
        val draft = rules.current().first { it.amount == 120 }
        assertThat(draft.enabled).isFalse()
        assertThat(draft.target).isEqualTo(RuleTarget.NoTarget)
        assertThat(draft.targetLabel).isEqualTo("German learning")
        assertThat(rules.current().first { it.amount == 60 }.enabled).isTrue()

        val social = viewModel(1)
        social.uiState.test {
            awaitItem()
            social.onEvent(CategoryDetailEvent.Delete(deleteRules = true))
            var next = awaitItem()
            while (next != CategoryDetailUiState.Deleted) next = awaitItem()
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(rules.current().map { it.amount }).containsExactly(120)
    }

    @Test
    fun `uncategorized lists only used apps without a category and offers no bulk add`() = runTest {
        viewModel(UNCATEGORIZED_ID).uiState.test {
            val state = awaitItem() as CategoryDetailUiState.Success
            assertThat(state.category).isNull()
            assertThat(state.members.map { it.app.label }).containsExactly("Browser")
            assertThat(state.candidates).isEmpty()
        }
    }

    private companion object {
        const val MIN = 60_000L
    }
}
