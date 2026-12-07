package com.vkoukoutsas.taskmonium.feature.goals

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CustomKind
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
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
        RuntimeEnvironment.getApplication(),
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
        assertThat(vm.closed.first()).isEqualTo(R.string.goals_msg_saved) // UX-31: shown on the screen underneath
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
        assertThat(vm.closed.first()).isEqualTo(R.string.goals_msg_saved)
        assertThat(rules.current().single().targetLabel).isEqualTo("Drink water")
    }

    @Test
    @Config(qualifiers = "el")
    fun `an example opens prefilled in Greek when locale is Greek`() = runTest {
        val vm = viewModel(template = GoalTemplate.WATER.name)
        val state = vm.editing()
        assertThat(state.form.name).isEqualTo("Νερό")
        assertThat(state.form.custom?.unit).isEqualTo("ποτήρια")

        vm.onEvent(RuleEditorEvent.Save)
        assertThat(vm.closed.first()).isEqualTo(R.string.goals_msg_saved)
        assertThat(rules.current().single().targetLabel).isEqualTo("Νερό")
    }

    @Test
    fun `the screen time example is a limit on all screen time`() = runTest {
        val form = viewModel(template = GoalTemplate.SCREEN_TIME_CAP.name).editing()
        assertThat(form.kind).isEqualTo(TargetKind.TOTAL)
        assertThat(form.form.type).isEqualTo(RuleType.LIMIT)
        assertThat(form.form.amount).isEqualTo(180)
    }

    @Test
    fun `direct numeric entry reaches non-preset screen time targets like 40 and 50 minutes`() = runTest {
        val vm = viewModel(packageName = "com.duolingo")
        assertThat(vm.editing().amountInput).isEqualTo("60")

        vm.onEvent(RuleEditorEvent.SetAmountInput("40"))
        var state = vm.editing()
        assertThat(state.amountInput).isEqualTo("40")
        assertThat(state.form.amount).isEqualTo(40)
        assertThat(state.problems).isEmpty()
        assertThat(state.isDirty).isTrue()

        vm.onEvent(RuleEditorEvent.SetAmountInput("50"))
        state = vm.editing()
        assertThat(state.amountInput).isEqualTo("50")
        assertThat(state.form.amount).isEqualTo(50)

        vm.onEvent(RuleEditorEvent.Save)
        assertThat(vm.closed.first()).isEqualTo(R.string.goals_msg_saved)
        assertThat(rules.current().single().amount).isEqualTo(50)
    }

    @Test
    fun `direct numeric entry types 10,500 steps without premature clamping and works for sessions and custom`() =
        runTest {
            val stepsVm = viewModel(domain = TrackingDomain.FITNESS.name)
            stepsVm.editing()
            for (partial in listOf("", "1", "10")) {
                stepsVm.onEvent(RuleEditorEvent.SetAmountInput(partial))
                val partialState = stepsVm.editing()
                assertThat(partialState.amountInput).isEqualTo(partial)
                assertThat(partialState.form.amount).isEqualTo(8_000)
                assertThat(partialState.problems).contains(RuleProblem.AMOUNT_OUT_OF_RANGE)
            }
            stepsVm.onEvent(RuleEditorEvent.SetAmountInput("105"))
            assertThat(stepsVm.editing().form.amount).isEqualTo(105)
            assertThat(stepsVm.editing().problems).isEmpty()

            stepsVm.onEvent(RuleEditorEvent.SetAmountInput("10500"))
            assertThat(stepsVm.editing().form.amount).isEqualTo(10_500)
            assertThat(stepsVm.editing().amountInput).isEqualTo("10500")
            stepsVm.onEvent(RuleEditorEvent.Save)
            stepsVm.closed.first()
            assertThat(rules.current().single().amount).isEqualTo(10_500)

            val sessionsVm = viewModel(domain = TrackingDomain.FITNESS.name)
            sessionsVm.editing()
            sessionsVm.onEvent(RuleEditorEvent.SelectFitness(FitnessChoice.CYCLING))
            sessionsVm.onEvent(RuleEditorEvent.SetActivityMeasure(RuleMetric.ACTIVITY_SESSIONS))
            sessionsVm.onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Weekly))
            sessionsVm.onEvent(RuleEditorEvent.SetAmountInput("4"))
            sessionsVm.onEvent(RuleEditorEvent.Save)
            sessionsVm.closed.first()
            assertThat(rules.current().last().amount).isEqualTo(4)

            val customVm = viewModel(domain = TrackingDomain.CUSTOM.name)
            customVm.editing()
            customVm.onEvent(RuleEditorEvent.SetName("Water"))
            customVm.onEvent(RuleEditorEvent.SetCustomKind(CustomKind.AMOUNT))
            customVm.onEvent(RuleEditorEvent.SetAmountInput("12"))
            customVm.onEvent(RuleEditorEvent.Save)
            customVm.closed.first()
            assertThat(rules.current().last().amount).isEqualTo(12)
        }

    @Test
    fun `invalid or out-of-range numeric input blocks save and clears once fixed`() = runTest {
        val vm = viewModel(packageName = "com.duolingo")
        vm.editing()

        for (invalid in listOf("", "0", "-5", "abc", "1441")) {
            vm.onEvent(RuleEditorEvent.SetAmountInput(invalid))
            val state = vm.editing()
            assertThat(state.problems).containsExactly(RuleProblem.AMOUNT_OUT_OF_RANGE)
            assertThat(state.isDirty).isTrue()
        }

        vm.onEvent(RuleEditorEvent.Save)
        val afterSaveAttempt = vm.editing()
        assertThat(afterSaveAttempt.showProblems).isTrue()
        assertThat(afterSaveAttempt.problems).containsExactly(RuleProblem.AMOUNT_OUT_OF_RANGE)
        assertThat(rules.current()).isEmpty()

        vm.onEvent(RuleEditorEvent.SetAmountInput("45"))
        assertThat(vm.editing().problems).isEmpty()
        vm.onEvent(RuleEditorEvent.Save)
        vm.closed.first()
        assertThat(rules.current().single().amount).isEqualTo(45)
    }

    @Test
    fun `steppers, presets, metric switches and period changes stay synced with direct numeric input`() = runTest {
        val vm = viewModel(packageName = "com.duolingo")
        vm.editing()

        // Valid input + stepper
        vm.onEvent(RuleEditorEvent.SetAmountInput("40"))
        vm.onEvent(RuleEditorEvent.SetAmount(55))
        assertThat(vm.editing().amountInput).isEqualTo("55")
        assertThat(vm.editing().form.amount).isEqualTo(55)

        // Out-of-range for Daily (2000 > 1440) becomes valid when switching to Weekly (max 10,080)
        vm.onEvent(RuleEditorEvent.SetAmountInput("2000"))
        assertThat(vm.editing().problems).contains(RuleProblem.AMOUNT_OUT_OF_RANGE)
        vm.onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Weekly))
        assertThat(vm.editing().form.amount).isEqualTo(2_000)
        assertThat(vm.editing().amountInput).isEqualTo("2000")
        assertThat(vm.editing().problems).isEmpty()

        // Switching back to Daily clamps 5000 -> 1440 and updates amountInput
        vm.onEvent(RuleEditorEvent.SetAmountInput("5000"))
        vm.onEvent(RuleEditorEvent.SetPeriod(RulePeriod.Daily))
        assertThat(vm.editing().form.amount).isEqualTo(1_440)
        assertThat(vm.editing().amountInput).isEqualTo("1440")
        assertThat(vm.editing().problems).isEmpty()

        // Switching fitness metric resets amountInput to the new metric's default
        val fitnessVm = viewModel(domain = TrackingDomain.FITNESS.name)
        fitnessVm.editing()
        fitnessVm.onEvent(RuleEditorEvent.SetAmountInput("99"))
        assertThat(fitnessVm.editing().problems).contains(RuleProblem.AMOUNT_OUT_OF_RANGE)
        fitnessVm.onEvent(RuleEditorEvent.SelectFitness(FitnessChoice.CYCLING))
        assertThat(fitnessVm.editing().form.amount).isEqualTo(30)
        assertThat(fitnessVm.editing().amountInput).isEqualTo("30")
        assertThat(fitnessVm.editing().problems).isEmpty()
    }

    @Test
    fun `custom goal step is capped at MAX_STEP`() = runTest {
        val vm = viewModel(domain = TrackingDomain.CUSTOM.name)
        vm.editing()
        vm.onEvent(RuleEditorEvent.SetCustomKind(CustomKind.AMOUNT))
        vm.onEvent(RuleEditorEvent.SetStep(RuleTarget.Custom.MAX_STEP + 50))
        assertThat(vm.editing().form.custom?.step).isEqualTo(RuleTarget.Custom.MAX_STEP)
    }
}
