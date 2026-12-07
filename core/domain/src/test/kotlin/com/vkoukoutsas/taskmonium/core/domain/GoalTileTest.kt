package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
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
}
