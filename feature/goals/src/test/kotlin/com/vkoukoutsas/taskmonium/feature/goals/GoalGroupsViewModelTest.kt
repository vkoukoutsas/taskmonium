package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.GoalGroupRepository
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.ZoneId

/** ACH-07: making, changing and deleting goal groups. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoalGroupsViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val res get() = RuntimeEnvironment.getApplication().resources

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
        assertThat(state.membersText(res, group)).isEqualTo("Walk")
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
        vm.onEvent(GoalGroupsEvent.RequestDelete(uid))
        val confirming = vm.success { it.confirmDelete != null }
        assertThat(confirming.confirmDelete?.uid).isEqualTo(uid)
        assertThat(confirming.groups).hasSize(1)

        vm.onEvent(GoalGroupsEvent.DismissDelete)
        val dismissed = vm.success { it.confirmDelete == null }
        assertThat(dismissed.groups).hasSize(1)
        assertThat(dismissed.draft).isNotNull()

        vm.onEvent(GoalGroupsEvent.RequestDelete(uid))
        vm.onEvent(GoalGroupsEvent.Delete(uid))
        val deleted = vm.success { it.groups.isEmpty() }
        assertThat(deleted.draft).isNull()
        assertThat(deleted.confirmDelete).isNull()
    }

    @Test
    fun `save trims leading and trailing whitespace before calling repository`() = runTest {
        val savedNames = mutableListOf<String>()
        val recordingGroups = object : GoalGroupRepository {
            override fun observeGroups() = groups.observeGroups()
            override suspend fun save(group: GoalGroup, nowMillis: Long): String {
                savedNames += group.name
                return groups.save(group, nowMillis)
            }

            override suspend fun delete(uid: String) = groups.delete(uid)
        }
        val vm = GoalGroupsViewModel(
            recordingGroups,
            rules,
            TestAppRepository(),
            TestCategoryRepository(),
            time,
        )
        vm.success()

        vm.onEvent(GoalGroupsEvent.New)
        vm.onEvent(GoalGroupsEvent.SetName("   Evening routine   "))
        vm.onEvent(GoalGroupsEvent.Save)
        vm.success { it.groups.isNotEmpty() }

        assertThat(savedNames).containsExactly("Evening routine")
    }

    @Test
    fun `members text names three and counts the rest`() {
        val goals = (1..5).map { GoalChoice("g$it", "Goal $it") }
        val state = GoalGroupsUiState.Success(emptyList(), goals)
        val group = GoalGroup("x", "All", ruleUids = goals.map { it.uid }.toSet())
        assertThat(state.membersText(res, group)).isEqualTo("Goal 1, Goal 2, Goal 3 and 2 more")
        assertThat(state.membersText(res, group.copy(ruleUids = emptySet()))).isEqualTo("No goals yet")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek members text names three and counts the rest`() {
        val goals = (1..5).map { GoalChoice("g$it", "Στόχος $it") }
        val state = GoalGroupsUiState.Success(emptyList(), goals)
        val group = GoalGroup("x", "Όλοι", ruleUids = goals.map { it.uid }.toSet())
        assertThat(state.membersText(res, group))
            .isEqualTo("Στόχος 1, Στόχος 2, Στόχος 3 και 2 ακόμη")
        assertThat(state.membersText(res, group.copy(ruleUids = emptySet())))
            .isEqualTo("Δεν υπάρχουν στόχοι ακόμη")
    }
}
