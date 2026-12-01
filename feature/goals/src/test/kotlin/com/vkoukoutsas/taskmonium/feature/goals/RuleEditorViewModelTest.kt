package com.vkoukoutsas.taskmonium.feature.goals

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId

class RuleEditorViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val rules = TestUsageRuleRepository()
    private val apps = TestAppRepository()
    private val categories = TestCategoryRepository()
    private val entries = TestGoalEntryRepository()
    private val archivedAt = 1_796_000_000_000L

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

    private fun viewModel(
        ruleId: Long = 0,
        packageName: String? = null,
        categoryId: Long = 0,
        domain: String? = null,
        template: String? = null,
    ) = RuleEditorViewModel(
        SavedStateHandle(
            mapOf(
                "ruleId" to ruleId,
                "packageName" to packageName,
                "categoryId" to categoryId,
                "domain" to domain,
                "template" to template,
            ),
        ),
        rules,
        apps,
        categories,
        entries,
        object : TimeSource {
            override fun nowMillis() = archivedAt
            override fun zone(): ZoneId = ZoneId.of("Europe/Berlin")
        },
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
            vm.onEvent(RuleEditorEvent.SetAmount(120))
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(vm.editing().target?.name).isEqualTo("German learning")
        vm.onEvent(RuleEditorEvent.Save)
        assertThat(vm.closed.first()).isEqualTo("Goal saved") // UX-31: shown on the screen underneath
        val saved = rules.current().single()
        assertThat(saved.target).isEqualTo(RuleTarget.CategoryTarget(2))
        assertThat(saved.type).isEqualTo(RuleType.MIN_GOAL)
        assertThat(saved.amount).isEqualTo(120)
        assertThat(saved.targetLabel).isEqualTo("German learning")
        assertThat(saved.enabled).isTrue()
    }

    @Test
    fun `a new fitness goal starts at 8,000 steps a day and switches to 3 rides a week`() = runTest {
        val vm = viewModel(domain = "FITNESS")
        val start = vm.editing()
        assertThat(start.domain).isEqualTo(TrackingDomain.FITNESS)
        assertThat(start.form.target).isEqualTo(RuleTarget.Fitness(RuleMetric.STEPS))
        assertThat(start.form.amount).isEqualTo(8000)
        assertThat(start.fitnessChoice).isEqualTo(FitnessChoice.STEPS)

        vm.onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Weekly))
        vm.onEvent(RuleEditorEvent.SelectFitness(FitnessChoice.CYCLING))
        assertThat(vm.editing().form.target)
            .isEqualTo(RuleTarget.Fitness(RuleMetric.ACTIVITY_MINUTES, ActivityGroup.CYCLING))
        assertThat(vm.editing().form.amount).isEqualTo(150) // a usual weekly amount for minutes
        vm.onEvent(RuleEditorEvent.SetActivityMeasure(RuleMetric.ACTIVITY_SESSIONS))
        assertThat(vm.editing().form.amount).isEqualTo(3)
        vm.onEvent(RuleEditorEvent.SetAmount(99)) // clamped to 10 a day × 7 days
        assertThat(vm.editing().form.amount).isEqualTo(70)
        vm.onEvent(RuleEditorEvent.SetAmount(3))
        vm.onEvent(RuleEditorEvent.Save)
        vm.closed.first()

        val saved = rules.current().single()
        assertThat(saved.target).isEqualTo(RuleTarget.Fitness(RuleMetric.ACTIVITY_SESSIONS, ActivityGroup.CYCLING))
        assertThat(saved.type).isEqualTo(RuleType.MIN_GOAL)
        assertThat(saved.amount).isEqualTo(3)
        assertThat(saved.period).isEqualTo(RulePeriod.Weekly)
        assertThat(saved.targetLabel).isEqualTo("Cycling")
    }

    @Test
    fun `editing a fitness goal opens the fitness editor`() = runTest {
        val id = rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 10_000))
        val state = viewModel(ruleId = id).editing()
        assertThat(state.domain).isEqualTo(TrackingDomain.FITNESS)
        assertThat(state.isNew).isFalse()
        assertThat(state.form.amount).isEqualTo(10_000)
    }

    /** UX-13: closing asks only when something was changed. */
    @Test
    fun `the form is dirty only after a change and clean again when undone`() = runTest {
        val id = rules.saveRule(UsageRule(0, RuleTarget.App("com.duolingo"), RuleType.LIMIT, 30))
        val vm = viewModel(ruleId = id)
        assertThat(vm.editing().isDirty).isFalse()
        vm.onEvent(RuleEditorEvent.SetAmount(45))
        assertThat(vm.editing().isDirty).isTrue()
        vm.onEvent(RuleEditorEvent.SetAmount(30))
        assertThat(vm.editing().isDirty).isFalse()

        val fresh = viewModel(domain = "FITNESS")
        assertThat(fresh.editing().isDirty).isFalse()
        fresh.onEvent(RuleEditorEvent.SetAmount(9000))
        assertThat(fresh.editing().isDirty).isTrue()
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
        vm.onEvent(RuleEditorEvent.SetAmount(0))
        assertThat(vm.editing().form.amount).isEqualTo(1)
        vm.onEvent(RuleEditorEvent.SetAmount(5000))
        assertThat(vm.editing().form.amount).isEqualTo(1440)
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
        vm.onEvent(RuleEditorEvent.SetAmount(5))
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
        vm.onEvent(RuleEditorEvent.SetAmount(180))
        vm.onEvent(RuleEditorEvent.Save)
        vm.closed.first()
        val saved = rules.current().single()
        assertThat(saved.id).isEqualTo(id)
        assertThat(saved.uid).isEqualTo(uid)
        assertThat(saved.target).isEqualTo(RuleTarget.TotalScreenTime)
        assertThat(saved.amount).isEqualTo(180)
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
        vm.onEvent(RuleEditorEvent.SetAmount(600)) // 10 h a week: more than a day allows
        assertThat(vm.editing().form.amount).isEqualTo(600)
        vm.onEvent(RuleEditorEvent.SetDays(emptySet())) // weekdays don't matter for a week
        vm.onEvent(RuleEditorEvent.Save)
        vm.closed.first()
        val weekly = rules.current().single()
        assertThat(weekly.period).isEqualTo(RulePeriod.Weekly)
        assertThat(weekly.amount).isEqualTo(600)

        val other = viewModel(ruleId = weekly.id)
        other.editing()
        other.onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Daily)) // back to a day: clamped to 24 h
        assertThat(other.editing().form.amount).isEqualTo(600)
        other.onEvent(RuleEditorEvent.SetAmount(5000))
        assertThat(other.editing().form.amount).isEqualTo(1440)
        val course = RulePeriod.Custom(java.time.LocalDate.of(2026, 12, 1), java.time.LocalDate.of(2026, 12, 14))
        other.onEvent(RuleEditorEvent.SetPeriod(course))
        other.onEvent(RuleEditorEvent.SetAmount(900))
        other.onEvent(RuleEditorEvent.SetDays(DayOfWeek.entries.toSet()))
        other.onEvent(RuleEditorEvent.Save)
        other.closed.first()
        assertThat(rules.current().single().period).isEqualTo(course)
        assertThat(rules.current().single().amount).isEqualTo(900)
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

    @Test
    fun `an example from the empty Goals screen opens prefilled and is saved only on Save`() = runTest {
        val vm = viewModel(template = GoalTemplate.WATER.name)
        val state = vm.editing()
        assertThat(state.isNew).isTrue()
        assertThat(state.domain).isEqualTo(TrackingDomain.CUSTOM)
        assertThat(state.form.name).isEqualTo("Drink water")
        assertThat(state.form.custom?.unit).isEqualTo("glasses")
        assertThat(state.form.amount).isEqualTo(8)
        assertThat(state.isDirty).isFalse()
        assertThat(rules.current()).isEmpty()

        vm.onEvent(RuleEditorEvent.Save)
        assertThat(vm.closed.first()).isEqualTo("Goal saved")
        assertThat(rules.current().single().targetLabel).isEqualTo("Drink water")
    }

    @Test
    fun `the screen time example is a limit on all screen time`() = runTest {
        val form = viewModel(template = GoalTemplate.SCREEN_TIME_CAP.name).editing()
        assertThat(form.kind).isEqualTo(TargetKind.TOTAL)
        assertThat(form.form.type).isEqualTo(RuleType.LIMIT)
        assertThat(form.form.amount).isEqualTo(180)
    }
}
