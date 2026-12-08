package com.vkoukoutsas.taskmonium.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

/** ACH-04 / I18N-01: the English names of achievements and the celebration that a notification posts. */
class AchievementTextsTest {
    private val day = LocalDate.of(2026, 12, 1)

    private fun achievement(
        kind: AchievementKind,
        threshold: Int,
        scope: AchievementScope = AchievementScope.RULE,
        name: String? = "Walk",
        source: ResultSource = ResultSource.FINAL,
    ) = Achievement(kind, scope, threshold, day, source, ruleName = name)

    @Test
    fun `titles name the goal and the count`() {
        assertThat(achievement(AchievementKind.COMPLETIONS, 1).title).isEqualTo("Walk: once")
        assertThat(achievement(AchievementKind.COMPLETIONS, 2).title).isEqualTo("Walk: twice")
        assertThat(achievement(AchievementKind.COMPLETIONS, 10, name = null).title).isEqualTo("A goal: 10 times")
        assertThat(achievement(AchievementKind.STREAK, 7).title).isEqualTo("Walk: 7 in a row")
        assertThat(achievement(AchievementKind.PERFECT_DAYS, 1).title).isEqualTo("1 perfect day")
        assertThat(achievement(AchievementKind.PERFECT_WEEKS, 4).title).isEqualTo("4 perfect weeks")
        assertThat(achievement(AchievementKind.PERFECT_RUN, 7).title).isEqualTo("7 perfect days in a row")
    }

    @Test
    fun `headlines add the area or all goals`() {
        assertThat(achievement(AchievementKind.PERFECT_DAYS, 10, AchievementScope.FITNESS).headline)
            .isEqualTo("10 perfect days · Fitness")
        assertThat(achievement(AchievementKind.PERFECT_DAYS, 10, AchievementScope.TOTAL).headline)
            .isEqualTo("10 perfect days · All goals")
        assertThat(achievement(AchievementKind.COMPLETIONS, 5).headline).isEqualTo("Walk: 5 times")
    }

    @Test
    fun `one achievement is named, several are summed up`() {
        val one = achievement(AchievementKind.COMPLETIONS, 5)
        assertThat(Celebrations.of(emptyList())).isNull()
        assertThat(Celebrations.of(listOf(one))).isEqualTo(Celebration("Achievement earned", "Walk: 5 times"))

        val history = (1..5).map { achievement(AchievementKind.COMPLETIONS, it, source = ResultSource.BACKFILL) }
        val summary = Celebrations.of(history)!!
        assertThat(summary.title).isEqualTo("You earned 5 achievements from your history")
        assertThat(summary.text).isEqualTo("Walk: 5 times, Walk: 4 times, Walk: 3 times and 2 more")
        assertThat(Celebrations.of(listOf(one, one))!!.text).isEqualTo("Walk: 5 times, Walk: 5 times")
        assertThat(Celebrations.of(listOf(one, one))!!.title).isEqualTo("You earned 2 achievements")
    }
}
