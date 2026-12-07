package com.vkoukoutsas.taskmonium.feature.goals

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.ZoneId

/** CMB-05 / REV-25: the combined editor's part choice, the "two are enough" hint and the saved draft. */
class CombinedEditorViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val rules = TestUsageRuleRepository()
    private val time = object : TimeSource {
        override fun nowMillis() = 0L
        override fun zone(): ZoneId = ZoneId.of("Europe/Berlin")
    }

    private fun viewModel(handle: SavedStateHandle = SavedStateHandle()) =
        CombinedEditorViewModel(handle, rules, TestAppRepository(), TestCategoryRepository(), time)

    private suspend fun CombinedEditorViewModel.editing() =
        uiState.first { it is CombinedEditorUiState.Editing } as CombinedEditorUiState.Editing

    private suspend fun goals(): List<String> = listOf("Walk", "Read", "Stretch").map { name ->
        val id = rules.saveRule(UsageRule(0, RuleTarget.Custom(), RuleType.MIN_GOAL, 1, targetLabel = name))
        rules.observeRule(id).first()!!.uid
    }

    @Test
    fun `a third goal is refused with a hint, un-ticking one clears the hint and makes room`() = runTest {
        val (walk, read, stretch) = goals()
        val vm = viewModel()
        vm.onEvent(CombinedEditorEvent.TogglePart(walk))
        vm.onEvent(CombinedEditorEvent.TogglePart(read))
        assertThat(vm.editing().form.partUids).containsExactly(walk, read).inOrder()
        assertThat(vm.editing().partsFullHint).isFalse()

        vm.onEvent(CombinedEditorEvent.TogglePart(stretch))
        assertThat(vm.editing().form.partUids).containsExactly(walk, read).inOrder()
        assertThat(vm.editing().partsFullHint).isTrue()

        vm.onEvent(CombinedEditorEvent.TogglePart(walk))
        assertThat(vm.editing().partsFullHint).isFalse()
        vm.onEvent(CombinedEditorEvent.TogglePart(stretch))
        assertThat(vm.editing().form.partUids).containsExactly(read, stretch).inOrder()
    }

    @Test
    fun `an unsaved form is restored after the process was killed, and not once it is back to the saved one`() =
        runTest {
            val (walk, read) = goals()
            val handle = SavedStateHandle()
            val first = viewModel(handle)
            assertThat(first.editing().isDirty).isFalse()
            first.onEvent(CombinedEditorEvent.TogglePart(walk))
            first.onEvent(CombinedEditorEvent.TogglePart(read))
            first.onEvent(CombinedEditorEvent.SetName("Move or learn"))

            // A new view model with the same saved state: the process came back.
            val restored = viewModel(handle).editing()
            assertThat(restored.form.partUids).containsExactly(walk, read).inOrder()
            assertThat(restored.form.name).isEqualTo("Move or learn")
            assertThat(restored.isDirty).isTrue()

            // Edited back to the empty form: nothing left to restore.
            val again = viewModel(handle)
            again.onEvent(CombinedEditorEvent.TogglePart(walk))
            again.onEvent(CombinedEditorEvent.TogglePart(read))
            again.onEvent(CombinedEditorEvent.SetName(""))
            val clean = viewModel(handle).editing()
            assertThat(clean.form.partUids).isEmpty()
            assertThat(clean.isDirty).isFalse()
        }
}
