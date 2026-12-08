package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import org.junit.Test
import java.time.LocalDate
import java.time.temporal.WeekFields

/** GOAL-20: windows that ended but are not stored yet are provisional. */
class ProvisionalWindowsTest {
    private val today = LocalDate.of(2026, 12, 9) // Wednesday
    private val daily = UsageRule(1, RuleTarget.TotalScreenTime, RuleType.MIN_GOAL, 30, uid = "d")
    private val weekly = daily.copy(period = RulePeriod.Weekly)

    private fun count(rule: UsageRule, lastStored: LocalDate?) =
        FinalizeRuleResultsUseCase.provisionalWindows(rule, lastStored, today, WeekFields.ISO)

    @Test
    fun `a daily goal has yesterday provisional until it is stored, today never counts`() {
        assertThat(count(daily, today.minusDays(2))).isEqualTo(1)
        assertThat(count(daily, today.minusDays(1))).isEqualTo(0)
        assertThat(count(daily, today.minusDays(5))).isEqualTo(4)
    }

    @Test
    fun `a weekly goal's last week is provisional until stored`() {
        val sunday = LocalDate.of(2026, 12, 6)
        assertThat(count(weekly, sunday.minusDays(7))).isEqualTo(1)
        assertThat(count(weekly, sunday)).isEqualTo(0)
    }

    @Test
    fun `nothing stored yet means no history card, so nothing provisional`() {
        assertThat(count(daily, null)).isEqualTo(0)
    }
}
