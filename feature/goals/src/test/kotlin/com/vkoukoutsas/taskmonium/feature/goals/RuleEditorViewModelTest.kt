package com.vkoukoutsas.taskmonium.feature.goals

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.DayOfWeek

class RuleEditorViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val rules = TestUsageRuleRepository()
    private val apps = TestAppRepository()
    private val categories = TestCategoryRepository()

    @Before
    fun setUp() {
        apps.setApps(
            listOf(
                TrackedApp("com.duolingo", "Duolingo", categoryId = 2),
                TrackedApp("com.launcher", "Launcher", isExcluded = true),
            ),
        )
        categories.setCategories(
            listOf(Category(1, "Entertainment", 0xFFD81B60), Category(2, "German learning", 0xFF43A047)),
        )
    }

    private fun viewModel(ruleId: Long = 0, packageName: String? = null, categoryId: Long = 0) = RuleEditorViewModel(
        SavedStateHandle(mapOf("ruleId" to ruleId, "packageName" to packageName, "categoryId" to categoryId)),
        rules,
        apps,
        categories,
    )

    private suspend fun RuleEditorViewModel.editing(): RuleEditorUiState.Editing =
        uiState.first { it is RuleEditorUiState.Editing } as RuleEditorUiState.Editing

    @Test
    fun `a category minimum goal is created step by step`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            var state = awaitItem()
            while (state !is RuleEditorUiState.Editing) state = awaitItem()
            assertThat(state.isNew).isTrue()
            assertThat(state.apps.map { it.label }).containsExactly("Duolingo") // hidden apps can't be chosen
            vm.onEvent(RuleEditorEvent.SelectKind(TargetKind.CATEGORY))
            vm.onEvent(RuleEditorEvent.SelectCategory(2))
            vm.onEvent(RuleEditorEvent.SetType(RuleType.MIN_GOAL))
            vm.onEvent(RuleEditorEvent.SetMinutes(120))
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(vm.editing().target?.name).isEqualTo("German learning")
        vm.onEvent(RuleEditorEvent.Save)
        vm.closed.first()
        val saved = rules.current().single()
        assertThat(saved.target).isEqualTo(RuleTarget.CategoryTarget(2))
        assertThat(saved.type).isEqualTo(RuleType.MIN_GOAL)
        assertThat(saved.targetMinutes).isEqualTo(120)
        assertThat(saved.targetLabel).isEqualTo("German learning")
        assertThat(saved.enabled).isTrue()
    }

    @Test
    fun `saving without a target shows the problem and saves nothing`() = runTest {
        val vm = viewModel()
        vm.editing()
        vm.onEvent(RuleEditorEvent.Save)
        val state = vm.editing()
        assertThat(state.showProblems).isTrue()
        assertThat(state.problems).containsExactly(RuleProblem.NO_TARGET)
        assertThat(rules.current()).isEmpty()
    }

    @Test
    fun `no active day is refused, minutes stay within 1 to 1440`() = runTest {
        val vm = viewModel(packageName = "com.duolingo")
        vm.editing()
        vm.onEvent(RuleEditorEvent.SetDays(emptySet()))
        vm.onEvent(RuleEditorEvent.SetMinutes(0))
        assertThat(vm.editing().form.minutes).isEqualTo(1)
        vm.onEvent(RuleEditorEvent.SetMinutes(5000))
        assertThat(vm.editing().form.minutes).isEqualTo(1440)
        vm.onEvent(RuleEditorEvent.Save)
        assertThat(vm.editing().problems).containsExactly(RuleProblem.NO_ACTIVE_DAYS)
        assertThat(rules.current()).isEmpty()

        vm.onEvent(RuleEditorEvent.ToggleDay(DayOfWeek.SATURDAY))
        vm.onEvent(RuleEditorEvent.Save)
        vm.closed.first()
        assertThat(rules.current().single().activeDays).containsExactly(DayOfWeek.SATURDAY)
    }

    @Test
    fun `opened from App Detail it is prefilled with the app (DET-04)`() = runTest {
        val vm = viewModel(packageName = "com.duolingo")
        val state = vm.editing()
        assertThat(state.kind).isEqualTo(TargetKind.APP)
        assertThat(state.target?.name).isEqualTo("Duolingo")
        vm.onEvent(RuleEditorEvent.SetType(RuleType.MIN_GOAL))
        vm.onEvent(RuleEditorEvent.SetMinutes(5))
        vm.onEvent(RuleEditorEvent.Save)
        vm.closed.first()
        assertThat(rules.current().single().target).isEqualTo(RuleTarget.App("com.duolingo"))
    }

    @Test
    fun `editing keeps id and uid, switching to total drops the app`() = runTest {
        val id = rules.saveRule(UsageRule(0, RuleTarget.App("com.duolingo"), RuleType.LIMIT, 30))
        val uid = rules.current().single().uid
        val vm = viewModel(ruleId = id)
        assertThat(vm.editing().isNew).isFalse()
        vm.onEvent(RuleEditorEvent.SelectKind(TargetKind.TOTAL))
        vm.onEvent(RuleEditorEvent.SetMinutes(180))
        vm.onEvent(RuleEditorEvent.Save)
        vm.closed.first()
        val saved = rules.current().single()
        assertThat(saved.id).isEqualTo(id)
        assertThat(saved.uid).isEqualTo(uid)
        assertThat(saved.target).isEqualTo(RuleTarget.TotalScreenTime)
        assertThat(saved.targetMinutes).isEqualTo(180)
    }

    @Test
    fun `a draft from a deleted category needs a new target before it can be turned on`() = runTest {
        val id = rules.saveRule(
            UsageRule(0, RuleTarget.NoTarget, RuleType.MIN_GOAL, 120, enabled = false, targetLabel = "Deutsch"),
        )
        val vm = viewModel(ruleId = id)
        assertThat(vm.editing().draftLabel).isEqualTo("Deutsch")
        vm.onEvent(RuleEditorEvent.SetEnabled(true))
        vm.onEvent(RuleEditorEvent.Save)
        assertThat(vm.editing().problems).containsExactly(RuleProblem.NO_TARGET)
        assertThat(rules.current().single().enabled).isFalse()

        vm.onEvent(RuleEditorEvent.SelectCategory(2))
        vm.onEvent(RuleEditorEvent.Save)
        vm.closed.first()
        val saved = rules.current().single()
        assertThat(saved.enabled).isTrue()
        assertThat(saved.target).isEqualTo(RuleTarget.CategoryTarget(2))
        assertThat(saved.targetLabel).isEqualTo("German learning")
    }

    @Test
    fun `a weekly goal and a custom-date goal keep their period, amounts follow the period's maximum`() = runTest {
        val vm = viewModel(categoryId = 2)
        vm.editing()
        vm.onEvent(RuleEditorEvent.SetType(RuleType.MIN_GOAL))
        vm.onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Weekly))
        vm.onEvent(RuleEditorEvent.SetMinutes(600)) // 10 h a week: more than a day allows
        assertThat(vm.editing().form.minutes).isEqualTo(600)
        vm.onEvent(RuleEditorEvent.SetDays(emptySet())) // weekdays don't matter for a week
        vm.onEvent(RuleEditorEvent.Save)
        vm.closed.first()
        val weekly = rules.current().single()
        assertThat(weekly.period).isEqualTo(RulePeriod.Weekly)
        assertThat(weekly.targetMinutes).isEqualTo(600)

        val other = viewModel(ruleId = weekly.id)
        other.editing()
        other.onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Daily)) // back to a day: clamped to 24 h
        assertThat(other.editing().form.minutes).isEqualTo(600)
        other.onEvent(RuleEditorEvent.SetMinutes(5000))
        assertThat(other.editing().form.minutes).isEqualTo(1440)
        val course = RulePeriod.Custom(java.time.LocalDate.of(2026, 12, 1), java.time.LocalDate.of(2026, 12, 14))
        other.onEvent(RuleEditorEvent.SetPeriod(course))
        other.onEvent(RuleEditorEvent.SetMinutes(900))
        other.onEvent(RuleEditorEvent.SetDays(DayOfWeek.entries.toSet()))
        other.onEvent(RuleEditorEvent.Save)
        other.closed.first()
        assertThat(rules.current().single().period).isEqualTo(course)
        assertThat(rules.current().single().targetMinutes).isEqualTo(900)
    }

    @Test
    fun `delete removes the rule and closes`() = runTest {
        val id = rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 180))
        val vm = viewModel(ruleId = id)
        vm.editing()
        vm.onEvent(RuleEditorEvent.Delete)
        vm.closed.first()
        assertThat(rules.current()).isEmpty()
    }

    @Test
    fun `a rule deleted meanwhile shows not found`() = runTest {
        assertThat(viewModel(ruleId = 42).uiState.first { it != RuleEditorUiState.Loading })
            .isEqualTo(RuleEditorUiState.NotFound)
    }
}
