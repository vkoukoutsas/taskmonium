package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.AchievementKind
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.DayMark
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.ResultStatus
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import com.vkoukoutsas.taskmonium.core.model.Streaks
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import com.vkoukoutsas.taskmonium.core.testing.repository.TestRuleResultRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale

/** GOAL-03 / CUS-11 / ACH-05: streaks from stored results. */
class StreaksTest {
    private val dec1 = LocalDate.of(2026, 12, 1)

    private fun day(i: Int, status: ResultStatus, uid: String = "walk", unit: ResultUnit = ResultUnit.PERIOD) =
        RuleResult(
            ruleUid = uid,
            unit = unit,
            window = DateWindow(dec1.plusDays(i.toLong()), dec1.plusDays(i.toLong())),
            status = status,
            amount = 1,
            target = 1,
            definition = "{}",
            source = ResultSource.FINAL,
            computedAtMs = 0,
        )

    @Test
    fun `paused, not running and unmeasured days neither count nor break, a miss ends the streak`() {
        val statuses = listOf(
            ResultStatus.MET, ResultStatus.MET, ResultStatus.PAUSED, ResultStatus.MET, // 3
            ResultStatus.NOT_MET, // 0
            ResultStatus.RESPECTED, ResultStatus.INACTIVE, ResultStatus.NO_DATA, ResultStatus.MET, // 2
        )
        val results = statuses.mapIndexed { i, status -> day(i, status) }.shuffled()

        val history = Streaks.history(results + day(0, ResultStatus.NOT_MET, unit = ResultUnit.DAY))

        assertThat(history.current).isEqualTo(2)
        assertThat(history.best).isEqualTo(3)
        assertThat(history.reached).isEqualTo(5)
        assertThat(history.counted).isEqualTo(6)
        assertThat(history.recent.map { it.status }).isEqualTo(statuses)
    }

    @Test
    fun `the last miss leaves no current streak, recent keeps the last 14`() {
        val results = (0 until 20).map { day(it, ResultStatus.MET) } + day(20, ResultStatus.OVER)
        val history = Streaks.history(results)
        assertThat(history.current).isEqualTo(0)
        assertThat(history.best).isEqualTo(20)
        assertThat(history.recent).hasSize(Streaks.RECENT)
        assertThat(history.recent.last().status).isEqualTo(ResultStatus.OVER)
    }

    @Test
    fun `streak achievements are earned on the day each length is first reached`() {
        val results = (0 until 5).map { day(it, ResultStatus.MET) } + day(5, ResultStatus.NOT_MET) +
            (6 until 14).map { day(it, ResultStatus.MET) }

        val earned = EarnAchievementsUseCase.streaks(results, mapOf("walk" to "Walk"))

        assertThat(earned.map { it.threshold }).containsExactly(3, 7)
        assertThat(earned.all { it.kind == AchievementKind.STREAK && it.ruleName == "Walk" }).isTrue()
        assertThat(earned.single { it.threshold == 3 }.earnedDay).isEqualTo(dec1.plusDays(2))
        assertThat(earned.single { it.threshold == 7 }.earnedDay).isEqualTo(dec1.plusDays(12))
        assertThat(EarnAchievementsUseCase.streaks(results, emptyMap())).isEmpty()
    }

    @Test
    fun `the use case follows the goal's stored results`() = runTest {
        val repository = TestRuleResultRepository()
        repository.store((0 until 4).map { day(it, ResultStatus.MET) } + day(0, ResultStatus.MET, uid = "read"), dec1)

        val history = ObserveGoalHistoryUseCase(repository, TestUserDataRepository())("walk").first()

        assertThat(history.current).isEqualTo(4)
        assertThat(history.recent).hasSize(4)
    }

    @Test
    fun `RANGE-10 a repeat goal's month calendar shows its day results`() = runTest {
        val repository = TestRuleResultRepository()
        val week = day(0, ResultStatus.MET).copy(window = DateWindow(dec1, dec1.plusDays(6)))
        val days = listOf(
            day(0, ResultStatus.MET, unit = ResultUnit.DAY),
            day(1, ResultStatus.NOT_MET, unit = ResultUnit.DAY),
            day(2, ResultStatus.INACTIVE, unit = ResultUnit.DAY),
        )
        repository.store(listOf(week) + days, dec1.plusDays(6))

        val history = ObserveGoalHistoryUseCase(repository, TestUserDataRepository())("walk").first()

        assertThat(history.recent).containsExactly(week) // streaks still count whole weeks
        assertThat(history.days).containsExactly(
            dec1,
            DayMark.REACHED,
            dec1.plusDays(1),
            DayMark.MISSED,
            dec1.plusDays(2),
            DayMark.NOT_COUNTED,
        )
    }

    @Test
    fun `the history carries the week start chosen in Settings for the month calendar`() = runTest {
        val repository = TestRuleResultRepository()
        repository.store(listOf(day(0, ResultStatus.MET)), dec1)
        val userData = TestUserDataRepository()

        userData.setWeekStart(WeekStart.ISO)
        val iso = ObserveGoalHistoryUseCase(repository, userData)("walk").first()
        assertThat(iso.weekFields?.firstDayOfWeek).isEqualTo(DayOfWeek.MONDAY)

        userData.setWeekStart(WeekStart.LOCALE)
        val locale = ObserveGoalHistoryUseCase(repository, userData)("walk").first()
        assertThat(locale.weekFields?.firstDayOfWeek).isEqualTo(WeekFields.of(Locale.getDefault()).firstDayOfWeek)
    }
}
