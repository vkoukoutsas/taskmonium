package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** RES-07 (3): a personal-goal entry belongs to the local day it was logged on, on DST days and across zones. */
class GoalEntryDayTest {
    private val rules = TestUsageRuleRepository()
    private val entries = TestGoalEntryRepository()
    private var now: Long = 0
    private var zone: ZoneId = BERLIN
    private val time = object : TimeSource {
        override fun nowMillis() = now
        override fun zone(): ZoneId = zone
    }
    private val log = LogCustomGoalUseCase(entries, rules, TestUserDataRepository(), time)
    private val water = UsageRule(0, RuleTarget.Custom(), RuleType.MIN_GOAL, 8, targetLabel = "Water")

    private fun setLocal(at: LocalDateTime, inZone: ZoneId = zone) {
        zone = inZone
        now = at.atZone(inZone).toInstant().toEpochMilli()
    }

    private suspend fun loggedDay(id: Long): LocalDate = log.log(id, 1)!!.day

    @Test
    fun `entries on the 23-hour and 25-hour days stay on those days`() = runTest {
        val id = rules.saveRule(water)
        // 2026-03-29: clocks go forward at 02:00 in Berlin (23 h day).
        setLocal(LocalDateTime.of(2026, 3, 29, 0, 30))
        assertThat(loggedDay(id)).isEqualTo(LocalDate.of(2026, 3, 29))
        setLocal(LocalDateTime.of(2026, 3, 29, 23, 30))
        assertThat(loggedDay(id)).isEqualTo(LocalDate.of(2026, 3, 29))
        // 2026-10-25: clocks go back at 03:00 (25 h day); the repeated hour and the evening are the same day.
        setLocal(LocalDateTime.of(2026, 10, 25, 2, 30))
        assertThat(loggedDay(id)).isEqualTo(LocalDate.of(2026, 10, 25))
        setLocal(LocalDateTime.of(2026, 10, 25, 23, 59))
        assertThat(loggedDay(id)).isEqualTo(LocalDate.of(2026, 10, 25))
    }

    @Test
    fun `after a zone change the same instant logs to the new local day`() = runTest {
        val id = rules.saveRule(water)
        setLocal(LocalDateTime.of(2026, 12, 1, 23, 0), ZoneId.of("Etc/GMT-12")) // 23:00 at UTC+12
        assertThat(loggedDay(id)).isEqualTo(LocalDate.of(2026, 12, 1))
        zone = ZoneId.of("Etc/GMT+12") // flew to UTC-12: one minute later it is still Nov 30 there
        now += 60_000
        assertThat(loggedDay(id)).isEqualTo(LocalDate.of(2026, 11, 30))
    }

    private companion object {
        val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")
    }
}
