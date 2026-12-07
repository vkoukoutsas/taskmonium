package com.vkoukoutsas.taskmonium.feature.fitness

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.ActivitySession
import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

/** FIT-19: the detail screen hides and shows a session; the session itself stays. */
class ActivityDetailViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val fitness = TestFitnessRepository().apply {
        setSessions(listOf(ActivitySession("ride", 0, 3_600_000, ActivityType.BIKING, null, "watch", 3_600_000)))
    }

    @Test
    fun `hiding keeps the session and flips the state`() = runTest {
        val vm = ActivityDetailViewModel(SavedStateHandle(mapOf("id" to "ride")), fitness)
        vm.uiState.test {
            var state = awaitItem()
            if (state == ActivityDetailUiState.Loading) state = awaitItem()
            assertThat((state as ActivityDetailUiState.Success).isHidden).isFalse()
            assertThat(hiddenActionLabel(state.isHidden)).isEqualTo(R.string.fitness_hide_from_totals)

            vm.setHidden(true)
            val hidden = awaitItem() as ActivityDetailUiState.Success
            assertThat(hidden.isHidden).isTrue()
            assertThat(hidden.session.id).isEqualTo("ride")
            assertThat(hiddenActionLabel(hidden.isHidden)).isEqualTo(R.string.fitness_show_in_totals)

            vm.setHidden(false)
            assertThat((awaitItem() as ActivityDetailUiState.Success).isHidden).isFalse()
        }
    }

    @Test
    fun `an unknown id is not found`() = runTest {
        ActivityDetailViewModel(SavedStateHandle(mapOf("id" to "nope")), fitness).uiState.test {
            var state = awaitItem()
            if (state == ActivityDetailUiState.Loading) state = awaitItem()
            assertThat(state).isEqualTo(ActivityDetailUiState.NotFound)
        }
    }
}
