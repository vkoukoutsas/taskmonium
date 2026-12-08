package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** GOAL-03 / CUS-11: the history card's texts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoalHistoryTextTest {
    private val res get() = RuntimeEnvironment.getApplication().resources

    @Test
    fun `streak and reached texts`() {
        assertThat(streakText(res, GoalHistory.EMPTY)).isEqualTo("No streak yet")
        assertThat(streakText(res, GoalHistory(4, 4, 4, 4, emptyList()))).isEqualTo("4 in a row · your best")
        assertThat(streakText(res, GoalHistory(0, 9, 9, 12, emptyList()))).isEqualTo("0 in a row · best 9")
        assertThat(reachedText(res, GoalHistory.EMPTY)).isEqualTo("Nothing counted yet")
        assertThat(reachedText(res, GoalHistory(1, 1, 1, 1, emptyList()))).isEqualTo("Reached 1 of 1 time")
        assertThat(reachedText(res, GoalHistory(0, 9, 9, 12, emptyList()))).isEqualTo("Reached 9 of 12 times")
        assertThat(stripDescription(res, emptyList())).isEqualTo("Last 0: 0 reached, 0 missed, 0 not counted")
    }

    @Test
    fun `GOAL-20 provisional periods are named only when there are some`() {
        assertThat(provisionalText(res, GoalHistory.EMPTY)).isNull()
        assertThat(provisionalText(res, GoalHistory.EMPTY.copy(provisional = 1)))
            .startsWith("1 period that ended is provisional.")
        assertThat(provisionalText(res, GoalHistory.EMPTY.copy(provisional = 2)))
            .startsWith("2 periods that ended are provisional.")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek streak and reached texts`() {
        assertThat(streakText(res, GoalHistory.EMPTY)).isEqualTo("Δεν υπάρχει σερί ακόμη")
        assertThat(streakText(res, GoalHistory(4, 4, 4, 4, emptyList())))
            .isEqualTo("4 στη σειρά · το καλύτερό σας")
        assertThat(reachedText(res, GoalHistory(1, 1, 1, 1, emptyList())))
            .isEqualTo("Επιτεύχθηκε 1 από 1 φορά")
        assertThat(reachedText(res, GoalHistory(0, 9, 9, 12, emptyList())))
            .isEqualTo("Επιτεύχθηκε 9 από 12 φορές")
    }
}
