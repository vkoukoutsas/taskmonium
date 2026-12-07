package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.GoalGroup
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalGroupRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.ZoneId

/** ACH-07: making, changing and deleting goal groups. */
class GoalGroupsViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val rules = TestUsageRuleRepository()
    private val groups = TestGoalGroupRepository()
    private val time = object : TimeSource {
        override fun nowMillis() = 1_000L
        override fun zone(): ZoneId = ZoneId.of("Europe/Berlin")
    }

    private fun viewModel() = GoalGroupsViewModel(groups, rules, TestAppRepository(), TestCategoryRepository(), time)

    private suspend fun GoalGroupsViewModel.success(check: (GoalGroupsUiState.Success) -> Boolean = { true }) =
        uiState.first { it is GoalGroupsUiState.Success && check(it) } as GoalGroupsUiState.Success

    private fun custom(name: String) = UsageRule(0, RuleTarget.Custom(), RuleType.MIN_GOAL, 1, targetLabel = name)

    @Test
    fun `a new group gets a name and goals, archived goals are not offered`() = runTest {
        val walk = rules.saveRule(custom("Walk"))
        val read = rules.saveRule(custom("Read"))
        rules.saveRule(custom("Old").copy(archivedAt = 5L))
        val vm = viewModel()
        assertThat(vm.success().goals.map { it.name }).containsExactly("Walk", "Read")

        vm.onEvent(GoalGroupsEvent.New)
        vm.onEvent(GoalGroupsEvent.Save) // no name: nothing saved
        assertThat(vm.success { it.draft != null }.draft!!.canSave).isFalse()
        vm.onEvent(GoalGroupsEvent.SetName("  Morning  "))
        vm.onEvent(GoalGroupsEvent.Toggle("uid-$walk"))
        vm.onEvent(GoalGroupsEvent.Toggle("uid-$read"))
        vm.onEvent(GoalGroupsEvent.Toggle("uid-$read"))
        vm.onEvent(GoalGroupsEvent.Save)

        val state = vm.success { it.groups.isNotEmpty() && it.draft == null }
        val group = state.groups.single()
        assertThat(group.name).isEqualTo("Morning")
        assertThat(group.ruleUids).containsExactly("uid-$walk")
        assertThat(group.createdAtMs).isEqualTo(1_000L)
        assertThat(state.membersText(group)).isEqualTo("Walk")
    }

    @Test
    fun `editing keeps the group, delete removes it`() = runTest {
        val walk = rules.saveRule(custom("Walk"))
        val uid = groups.save(
            GoalGroup("", "Morning", ruleUids = setOf("uid-$walk")),
            10L,
        )
        val vm = viewModel()
        vm.success { it.groups.isNotEmpty() }

        vm.onEvent(GoalGroupsEvent.Edit(uid))
        assertThat(vm.success { it.draft != null }.draft!!.ruleUids).containsExactly("uid-$walk")
        vm.onEvent(GoalGroupsEvent.SetName("Evening"))
        vm.onEvent(GoalGroupsEvent.Save)
        val renamed = vm.success { it.groups.singleOrNull()?.name == "Evening" }.groups.single()
        assertThat(renamed.uid).isEqualTo(uid)
        assertThat(renamed.createdAtMs).isEqualTo(10L)

        vm.onEvent(GoalGroupsEvent.Edit(uid))
        vm.onEvent(GoalGroupsEvent.Delete(uid))
        assertThat(vm.success { it.groups.isEmpty() }.draft).isNull()
    }

    @Test
    fun `members text names three and counts the rest`() {
        val goals = (1..5).map { GoalChoice("g$it", "Goal $it") }
        val state = GoalGroupsUiState.Success(emptyList(), goals)
        val group = GoalGroup("x", "All", ruleUids = goals.map { it.uid }.toSet())
        assertThat(state.membersText(group)).isEqualTo("Goal 1, Goal 2, Goal 3 and 2 more")
        assertThat(state.membersText(group.copy(ruleUids = emptySet()))).isEqualTo("No goals yet")
    }
}
