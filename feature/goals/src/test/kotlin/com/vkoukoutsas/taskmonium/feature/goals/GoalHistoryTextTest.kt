package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import org.junit.Test

/** GOAL-03 / CUS-11: the history card's texts. */
class GoalHistoryTextTest {
    @Test
    fun `streak and reached texts`() {
        assertThat(streakText(GoalHistory.EMPTY)).isEqualTo("No streak yet")
        assertThat(streakText(GoalHistory(4, 4, 4, 4, emptyList()))).isEqualTo("4 in a row · your best")
        assertThat(streakText(GoalHistory(0, 9, 9, 12, emptyList()))).isEqualTo("0 in a row · best 9")
        assertThat(reachedText(GoalHistory.EMPTY)).isEqualTo("Nothing counted yet")
        assertThat(reachedText(GoalHistory(1, 1, 1, 1, emptyList()))).isEqualTo("Reached 1 of 1 time")
        assertThat(reachedText(GoalHistory(0, 9, 9, 12, emptyList()))).isEqualTo("Reached 9 of 12 times")
        assertThat(stripDescription(emptyList())).isEqualTo("Last 0: 0 reached, 0 missed, 0 not counted")
    }
}
