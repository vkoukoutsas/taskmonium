package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.AchievementKind
import com.vkoukoutsas.taskmonium.core.model.AchievementScope
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/** ACH-04: the card on each goal. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoalBadgesTest {
    private val res get() = RuntimeEnvironment.getApplication().resources
    private val dec1 = LocalDate.of(2026, 12, 1)

    private fun earned(uid: String?, threshold: Int, day: LocalDate, scope: AchievementScope = AchievementScope.RULE) =
        Achievement(AchievementKind.COMPLETIONS, scope, threshold, day, ResultSource.FINAL, ruleUid = uid)

    @Test
    fun `keeps only this goal's own achievements, newest first`() {
        val all = listOf(
            earned("walk", 1, dec1),
            earned("walk", 5, dec1.plusDays(4)),
            earned("read", 1, dec1),
            earned(null, 1, dec1, AchievementScope.TOTAL),
        )

        val badges = GoalBadges.of("walk", all, completions = 7, hasResults = true)!!

        assertThat(badges.earned.map { it.threshold }).containsExactly(5, 1).inOrder()
        assertThat(badges.next).isEqualTo(10)
        assertThat(badges.left).isEqualTo(3)
        assertThat(badgesTitle(res, badges)).isEqualTo("Achievements · 2")
        assertThat(badgesNextText(res, badges)).isEqualTo("3 more for 10 · 7 so far")
    }

    @Test
    fun `no card before the goal has results`() {
        assertThat(GoalBadges.of("walk", emptyList(), completions = 0, hasResults = false)).isNull()
    }

    @Test
    fun `texts before the first and one before the next`() {
        val none = GoalBadges(emptyList(), completions = 0)
        assertThat(badgesTitle(res, none)).isEqualTo("Achievements")
        assertThat(badgesNextText(res, none))
            .isEqualTo("Reach it once for its first achievement")
        assertThat(badgesNextText(res, GoalBadges(emptyList(), completions = 4)))
            .isEqualTo("1 more for 5 · 4 so far")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek badge texts`() {
        val none = GoalBadges(emptyList(), completions = 0)
        assertThat(badgesTitle(res, none)).isEqualTo("Επιτεύγματα")
        assertThat(badgesNextText(res, none))
            .isEqualTo("Επιτύχετέ το μία φορά για το πρώτο του επίτευγμα")
        assertThat(badgesNextText(res, GoalBadges(emptyList(), completions = 4)))
            .isEqualTo("1 ακόμη για 5 · 4 μέχρι τώρα")
    }
}
