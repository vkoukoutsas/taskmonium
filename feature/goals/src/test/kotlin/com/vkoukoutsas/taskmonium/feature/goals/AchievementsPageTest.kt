package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.domain.EarnAchievementsUseCase
import com.vkoukoutsas.taskmonium.core.domain.EarnAchievementsUseCase.GoalMilestone
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.AchievementKind
import com.vkoukoutsas.taskmonium.core.model.AchievementScope
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.ResultStatus
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** ACH-04: texts, celebrations, sections and "next up". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AchievementsPageTest {
    private val res get() = RuntimeEnvironment.getApplication().resources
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
    fun `localized titles and headlines read naturally`() {
        val walk = achievement(AchievementKind.COMPLETIONS, 1, AchievementScope.RULE, name = "Walk")
        assertThat(achievementHeadline(res, walk)).isEqualTo("Walk: once")
        assertThat(achievementTitle(res, walk.copy(threshold = 10))).isEqualTo("Walk: 10 times")
        assertThat(achievementHeadline(res, achievement(AchievementKind.PERFECT_DAYS, 1)))
            .isEqualTo("1 perfect day · All goals")
        assertThat(achievementHeadline(res, achievement(AchievementKind.PERFECT_WEEKS, 5, AchievementScope.FITNESS)))
            .isEqualTo("5 perfect weeks · Fitness")
        assertThat(
            achievementHeadline(
                res,
                achievement(AchievementKind.PERFECT_RUN, 7, AchievementScope.GROUP, scopeName = "Morning"),
            ),
        ).isEqualTo("7 perfect days in a row · Morning")
    }

    @Test
    fun `celebration message names one achievement or summarizes many`() {
        val one = achievement(AchievementKind.PERFECT_DAYS, 10, AchievementScope.PERSONAL)
        assertThat(celebrationMessageText(res, listOf(one)))
            .isEqualTo("Achievement earned: 10 perfect days · Personal")
        assertThat(celebrationMessageText(res, emptyList())).isEmpty()

        val history = (1..5).map { achievement(AchievementKind.PERFECT_DAYS, it, source = ResultSource.BACKFILL) }
        assertThat(celebrationMessageText(res, history))
            .isEqualTo("You earned 5 achievements from your history")
        assertThat(celebrationMessageText(res, history + one)).isEqualTo("You earned 6 achievements")
    }

    @Test
    fun `sections group kinds, newest first, empty sections left out`() {
        val old = achievement(AchievementKind.COMPLETIONS, 1, AchievementScope.RULE, day = dec5.minusDays(3))
        val new = achievement(AchievementKind.COMPLETIONS, 5, AchievementScope.RULE)
        val month = achievement(AchievementKind.PERFECT_MONTHS, 1)
        val run = achievement(AchievementKind.PERFECT_RUN, 3)

        val sections = AchievementsViewModel.sections(listOf(old, month, new, run))

        assertThat(sections.map { it.titleRes }).containsExactly(
            R.string.goals_ach_section_goals,
            R.string.goals_ach_section_perfect_weeks_months,
            R.string.goals_ach_section_runs,
        ).inOrder()
        assertThat(sections.map { res.getString(it.titleRes) })
            .containsExactly("Goals", "Perfect weeks and months", "Runs")
            .inOrder()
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
        assertThat(nextText(res, GoalMilestone("w", "Walk", 8, 10))).isEqualTo("2 more for 10 · 8 so far")
        val dates = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)
        val fromHistory =
            achievement(AchievementKind.PERFECT_DAYS, 1, AchievementScope.FITNESS, source = ResultSource.BACKFILL)
        assertThat(earnedText(res, fromHistory, dates)).isEqualTo("Fitness · 5 Dec 2026 · from your history")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek achievement headlines, sections and celebrations use Greek strings`() {
        val walk = achievement(AchievementKind.COMPLETIONS, 1, AchievementScope.RULE, name = "Περπάτημα")
        assertThat(achievementHeadline(res, walk)).isEqualTo("Περπάτημα: μία φορά")
        assertThat(achievementHeadline(res, achievement(AchievementKind.PERFECT_WEEKS, 5, AchievementScope.FITNESS)))
            .isEqualTo("5 τέλειες εβδομάδες · Άσκηση")

        val history = (1..2).map { achievement(AchievementKind.PERFECT_DAYS, it, source = ResultSource.BACKFILL) }
        assertThat(celebrationMessageText(res, history))
            .isEqualTo("Κερδίσατε 2 επιτεύγματα από το ιστορικό σας")
        assertThat(nextText(res, GoalMilestone("w", "Περπάτημα", 8, 10)))
            .isEqualTo("2 ακόμη για 10 · 8 μέχρι τώρα")
        assertThat(res.getString(R.string.goals_ach_section_perfect_weeks_months))
            .isEqualTo("Τέλειες εβδομάδες και μήνες")
    }
}
