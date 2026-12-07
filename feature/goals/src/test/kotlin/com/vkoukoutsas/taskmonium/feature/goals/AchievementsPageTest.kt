package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.domain.EarnAchievementsUseCase
import com.vkoukoutsas.taskmonium.core.domain.EarnAchievementsUseCase.GoalMilestone
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.AchievementKind
import com.vkoukoutsas.taskmonium.core.model.AchievementScope
import com.vkoukoutsas.taskmonium.core.model.Celebrations
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.ResultStatus
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import com.vkoukoutsas.taskmonium.core.model.headline
import com.vkoukoutsas.taskmonium.core.model.title
import org.junit.Test
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** ACH-04: texts, celebrations, sections and "next up". */
class AchievementsPageTest {
    private val dec5 = LocalDate.of(2026, 12, 5)

    private fun achievement(
        kind: AchievementKind,
        threshold: Int,
        scope: AchievementScope = AchievementScope.TOTAL,
        day: LocalDate = dec5,
        source: ResultSource = ResultSource.FINAL,
        name: String? = null,
        scopeName: String? = null,
    ) = Achievement(kind, scope, threshold, day, source, ruleName = name, scopeName = scopeName)

    @Test
    fun `titles and headlines read naturally`() {
        val walk = achievement(AchievementKind.COMPLETIONS, 1, AchievementScope.RULE, name = "Walk")
        assertThat(walk.headline).isEqualTo("Walk: once")
        assertThat(walk.copy(threshold = 10).title).isEqualTo("Walk: 10 times")
        assertThat(achievement(AchievementKind.PERFECT_DAYS, 1).headline).isEqualTo("1 perfect day · All goals")
        assertThat(achievement(AchievementKind.PERFECT_WEEKS, 5, AchievementScope.FITNESS).headline)
            .isEqualTo("5 perfect weeks · Fitness")
        assertThat(achievement(AchievementKind.PERFECT_RUN, 7, AchievementScope.GROUP, scopeName = "Morning").headline)
            .isEqualTo("7 perfect days in a row · Morning")
    }

    @Test
    fun `one achievement is celebrated by name, several as a summary, history said so`() {
        val one = achievement(AchievementKind.PERFECT_DAYS, 10, AchievementScope.PERSONAL)
        assertThat(Celebrations.of(listOf(one))?.text).isEqualTo("10 perfect days · Personal")
        assertThat(Celebrations.of(emptyList())).isNull()

        val history = (1..5).map { achievement(AchievementKind.PERFECT_DAYS, it, source = ResultSource.BACKFILL) }
        val summary = Celebrations.of(history)!!
        assertThat(summary.title).isEqualTo("You earned 5 achievements from your history")
        assertThat(summary.text).isEqualTo(
            "5 perfect days · All goals, 4 perfect days · All goals, 3 perfect days · All goals and 2 more",
        )
        assertThat(Celebrations.of(history + one)!!.title).isEqualTo("You earned 6 achievements")
    }

    @Test
    fun `sections group kinds, newest first, empty sections left out`() {
        val old = achievement(AchievementKind.COMPLETIONS, 1, AchievementScope.RULE, day = dec5.minusDays(3))
        val new = achievement(AchievementKind.COMPLETIONS, 5, AchievementScope.RULE)
        val month = achievement(AchievementKind.PERFECT_MONTHS, 1)
        val run = achievement(AchievementKind.PERFECT_RUN, 3)

        val sections = AchievementsViewModel.sections(listOf(old, month, new, run))

        assertThat(sections.map { it.title }).containsExactly("Goals", "Perfect weeks and months", "Runs").inOrder()
        assertThat(sections.first().achievements).containsExactly(new, old).inOrder()
    }

    @Test
    fun `next up counts each goal's completions, closest milestone first`() {
        fun met(uid: String, day: Int) = RuleResult(
            ruleUid = uid,
            unit = ResultUnit.PERIOD,
            window = DateWindow(dec5.plusDays(day.toLong()), dec5.plusDays(day.toLong())),
            status = ResultStatus.MET,
            amount = 1,
            target = 1,
            definition = "{}",
            source = ResultSource.FINAL,
            computedAtMs = 0,
        )
        val results = (0 until 8).map { met("walk", it) } + (0 until 4).map { met("read", it) }

        val names = mapOf("walk" to "Walk", "read" to "Read", "new" to "New")
        val next = EarnAchievementsUseCase.milestones(results, names)

        assertThat(next.map { it.name }).containsExactly("New", "Read", "Walk").inOrder()
        assertThat(next.single { it.name == "Walk" }.next).isEqualTo(10)
        assertThat(nextText(GoalMilestone("w", "Walk", 8, 10))).isEqualTo("2 more for 10 · 8 so far")
        val dates = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)
        val fromHistory =
            achievement(AchievementKind.PERFECT_DAYS, 1, AchievementScope.FITNESS, source = ResultSource.BACKFILL)
        assertThat(earnedText(fromHistory, dates)).isEqualTo("Fitness · 5 Dec 2026 · from your history")
    }
}
