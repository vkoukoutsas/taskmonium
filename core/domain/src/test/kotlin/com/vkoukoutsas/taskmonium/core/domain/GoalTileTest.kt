package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** CUS-14: the Quick Settings tile picks a running personal goal and logs one step of it. */
class GoalTileTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 2) // Wednesday
    private val rules = TestUsageRuleRepository()
    private val entries = TestGoalEntryRepository()
    private val userData = TestUserDataRepository()
    private val time = object : TimeSource {
        override fun nowMillis() = today.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        override fun zone(): ZoneId = this@GoalTileTest.zone
    }
    private val tile = GoalTileUseCase(
        EvaluateCustomGoalsUseCase(entries, rules, userData),
        LogCustomGoalUseCase(entries, rules, userData, time),
        time,
    )

    private val vitamin = UsageRule(0, RuleTarget.Custom(icon = "💊"), RuleType.MIN_GOAL, 1, targetLabel = "Vitamin D")
    private val water = UsageRule(
        0,
        RuleTarget.Custom(CustomKind.AMOUNT, unit = "glasses", step = 2),
        RuleType.MIN_GOAL,
        8,
        targetLabel = "Water",
    )

    @Test
    fun `no personal goal running leaves the tile unavailable`() = runTest {
        assertThat(tile.state()).isNull()
        rules.saveRule(vitamin.copy(enabled = false))
        rules.saveRule(water.copy(activeDays = setOf(DayOfWeek.MONDAY)))
        assertThat(tile.state()).isNull()
        assertThat(tile.log()).isNull()
    }

    @Test
    fun `a tap logs the first unreached goal, then the tile moves on`() = runTest {
        val vitaminId = rules.saveRule(vitamin)
        val waterId = rules.saveRule(water)
        assertThat(tile.state()).isEqualTo(GoalTileState(vitaminId, "Vitamin D", "Not done yet", done = false))

        assertThat(tile.log()).isEqualTo(GoalTileState(vitaminId, "Vitamin D", "Done", done = true))
        assertThat(tile.state()).isEqualTo(GoalTileState(waterId, "Water", "0 of 8 glasses", done = false))
        assertThat(tile.log()?.subtitle).isEqualTo("2 of 8 glasses")
    }

    @Test
    fun `when every goal is reached the tile shows the first as done and a tap logs nothing`() = runTest {
        val vitaminId = rules.saveRule(vitamin)
        tile.log()
        val done = GoalTileState(vitaminId, "Vitamin D", "Done", done = true)
        assertThat(tile.state()).isEqualTo(done)
        assertThat(tile.log()).isEqualTo(done) // never unchecked from the tile
        assertThat(tile.state()).isEqualTo(done)
    }

    /** REV-03: parts made inside a combined goal (CMB-01) have no tile of their own. */
    @Test
    fun `a part made inside a combined goal never gets the tile`() = runTest {
        rules.saveRule(vitamin.copy(targetLabel = "Part", partOnly = true))
        assertThat(tile.state()).isNull()
        assertThat(tile.log()).isNull()
        assertThat(entries.current()).isEmpty()

        val waterId = rules.saveRule(water)
        assertThat(tile.state()?.ruleId).isEqualTo(waterId) // the part comes first but is skipped
        tile.log()
        assertThat(entries.current().map { it.ruleUid }).containsExactly("uid-$waterId")
    }

    @Test
    fun `pick skips parts made inside a combined goal even when they are the only unreached goal`() {
        val part = vitamin.copy(id = 1, uid = "part", targetLabel = "Part", partOnly = true)
        val reached = water.copy(id = 2, uid = "water")
        val window = DateWindow(today, today)
        val goals = listOf(
            RuleProgress(part, 0, RuleStatus.ON_TRACK, window),
            RuleProgress(reached, 8, RuleStatus.REACHED, window),
        )
        assertThat(GoalTileUseCase.pick(goals)).isEqualTo(GoalTileState(2, "Water", "8 of 8 glasses", done = true))
        assertThat(GoalTileUseCase.pick(goals.take(1))).isNull()
    }

    /** REV-03: a repeat-count goal (CMB-07) runs on the tile as today's day of it. */
    @Test
    fun `a repeat-count goal is on the tile as its current day`() = runTest {
        val walkId = rules.saveRule(
            vitamin.copy(
                targetLabel = "Walk",
                period = RulePeriod.Weekly,
                repeat = RuleRepeat(RepeatUnit.DAY, 3),
            ),
        )
        entries.log("uid-$walkId", today.minusDays(1), 1, 0) // done yesterday: today is still to do

        assertThat(tile.state()).isEqualTo(GoalTileState(walkId, "Walk", "Not done yet", done = false))
        assertThat(tile.log()).isEqualTo(GoalTileState(walkId, "Walk", "Done", done = true))
        assertThat(entries.current().map { it.day }).containsExactly(today.minusDays(1), today)
        assertThat(tile.log()?.done).isTrue() // never unchecked from the tile
        assertThat(entries.current()).hasSize(2)
    }

    @Test
    fun `a repeat-count amount goal counts today's amount and is not running on a day it is off`() = runTest {
        val waterId = rules.saveRule(
            water.copy(period = RulePeriod.Weekly, repeat = RuleRepeat(RepeatUnit.DAY, 5)),
        )
        entries.log("uid-$waterId", today.minusDays(1), 8, 0)
        assertThat(tile.state()).isEqualTo(GoalTileState(waterId, "Water", "0 of 8 glasses", done = false))
        assertThat(tile.log()?.subtitle).isEqualTo("2 of 8 glasses")

        val mondaysOnly = rules.observeRule(waterId).first()!!
            .copy(activeDays = setOf(DayOfWeek.MONDAY), repeat = RuleRepeat(RepeatUnit.DAY, 1))
        rules.saveRule(mondaysOnly)
        assertThat(tile.state()).isNull() // Wednesday isn't one of its days
    }
}
