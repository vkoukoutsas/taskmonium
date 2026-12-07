package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestNotificationLogRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/**
 * REV-03: repeat-count custom goals (CMB-07) are quick-logged, "−"-ed and logged from a reminder against their current
 * day or week, never against earlier days or weeks of their period.
 */
class RepeatCustomGoalLoggingTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val monday = LocalDate.of(2026, 12, 7) // ISO week Dec 7 – 13
    private val tuesday = LocalDate.of(2026, 12, 8)
    private val friday = LocalDate.of(2026, 12, 11)
    private val saturday = LocalDate.of(2026, 12, 12)
    private var today = monday
    private val time = object : TimeSource {
        override fun nowMillis() = today.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        override fun zone(): ZoneId = this@RepeatCustomGoalLoggingTest.zone
    }
    private val rules = TestUsageRuleRepository()
    private val entries = TestGoalEntryRepository()
    private val userData = TestUserDataRepository()
    private val evaluate = EvaluateCustomGoalsUseCase(entries, rules, userData)
    private val log = LogCustomGoalUseCase(entries, rules, userData, time)
    private val clock get() = ClockSnapshot(time.nowMillis(), zone)

    /** "Walk on 3 days a week". */
    private val walk = UsageRule(
        0,
        RuleTarget.Custom(),
        RuleType.MIN_GOAL,
        1,
        period = RulePeriod.Weekly,
        targetLabel = "Walk",
        repeat = RuleRepeat(RepeatUnit.DAY, 3),
    )

    /** "8 glasses on 5 days a week". */
    private val water = UsageRule(
        0,
        RuleTarget.Custom(CustomKind.AMOUNT, unit = "glasses", step = 2),
        RuleType.MIN_GOAL,
        8,
        period = RulePeriod.Weekly,
        targetLabel = "Water",
        repeat = RuleRepeat(RepeatUnit.DAY, 5),
    )

    private fun amountOn(id: Long, day: LocalDate): Int =
        entries.current().filter { it.ruleUid == "uid-$id" && it.day == day }.sumOf { it.amount }

    // ---- Quick log and "−" ----

    @Test
    fun `a check goal done yesterday is logged again today, not unchecked`() = runTest {
        val id = rules.saveRule(walk)
        assertThat(log.quickLog(id)).isInstanceOf(QuickLogResult.Added::class.java)

        today = tuesday
        val added = log.quickLog(id)
        assertThat(added).isInstanceOf(QuickLogResult.Added::class.java)
        assertThat(added!!.entry.day).isEqualTo(tuesday)
        assertThat(amountOn(id, monday)).isEqualTo(1)
        assertThat(amountOn(id, tuesday)).isEqualTo(1)
    }

    @Test
    fun `a second tap unchecks today only and the reminder action never unchecks`() = runTest {
        val id = rules.saveRule(walk)
        log.quickLog(id)
        today = tuesday
        log.quickLog(id)

        assertThat(log.quickLog(id, uncheck = false)).isNull() // done today: nothing changes
        val removed = log.quickLog(id)
        assertThat(removed).isInstanceOf(QuickLogResult.Removed::class.java)
        assertThat(removed!!.entry.day).isEqualTo(tuesday)
        assertThat(amountOn(id, monday)).isEqualTo(1)
        assertThat(amountOn(id, tuesday)).isEqualTo(0)

        assertThat(log.quickLog(id)).isInstanceOf(QuickLogResult.Added::class.java) // ticked again, not Monday's
        assertThat(amountOn(id, monday)).isEqualTo(1)
    }

    @Test
    fun `minus on a check goal removes only today's entry`() = runTest {
        val id = rules.saveRule(walk)
        log.quickLog(id)
        today = tuesday

        assertThat(log.removeLatest(id)).isNull() // nothing logged today
        assertThat(amountOn(id, monday)).isEqualTo(1)
    }

    @Test
    fun `an amount goal adds its step today and minus never reaches into yesterday`() = runTest {
        val id = rules.saveRule(water)
        repeat(4) { log.quickLog(id) } // Monday: 8 of 8
        assertThat(amountOn(id, monday)).isEqualTo(8)

        today = tuesday
        val added = log.quickLog(id)
        assertThat(added).isInstanceOf(QuickLogResult.Added::class.java)
        assertThat(added!!.entry.amount).isEqualTo(2)
        assertThat(amountOn(id, tuesday)).isEqualTo(2)

        assertThat(log.removeLatest(id)?.day).isEqualTo(tuesday)
        assertThat(log.removeLatest(id)).isNull()
        assertThat(amountOn(id, monday)).isEqualTo(8)
        assertThat(amountOn(id, tuesday)).isEqualTo(0)
    }

    @Test
    fun `a weekly-unit goal logs and removes in this week only, not earlier weeks of the month`() = runTest {
        // "3 gym sessions in 3 weeks a month"; Tuesday Dec 15 is in the ISO week Dec 14 – 20.
        val id = rules.saveRule(
            water.copy(
                targetLabel = "Gym",
                amount = 3,
                target = RuleTarget.Custom(CustomKind.CHECK),
                period = RulePeriod.Monthly,
                repeat = RuleRepeat(RepeatUnit.WEEK, 3),
            ),
        )
        entries.log("uid-$id", LocalDate.of(2026, 12, 8), 3, 0) // last week: done

        today = LocalDate.of(2026, 12, 15)
        assertThat(log.removeLatest(id)).isNull()
        assertThat(log.quickLog(id)).isInstanceOf(QuickLogResult.Added::class.java) // 1 of 3 this week
        assertThat(log.removeLatest(id)?.day).isEqualTo(today)
        assertThat(amountOn(id, LocalDate.of(2026, 12, 8))).isEqualTo(3)
    }

    @Test
    fun `on a day the goal is off, a log stays on that day and minus touches nothing else`() = runTest {
        val weekdays = DayOfWeek.entries.filter { it != DayOfWeek.SATURDAY && it != DayOfWeek.SUNDAY }.toSet()
        val id = rules.saveRule(walk.copy(activeDays = weekdays))
        today = friday
        log.quickLog(id)

        today = saturday
        assertThat(log.removeLatest(id)).isNull()
        val added = log.quickLog(id)
        assertThat(added).isInstanceOf(QuickLogResult.Added::class.java) // not Friday's entry unchecked
        assertThat(added!!.entry.day).isEqualTo(saturday)
        assertThat(amountOn(id, friday)).isEqualTo(1)
    }

    // ---- Current units ----

    @Test
    fun `current units evaluate a repeat-count goal as today, same id, in the rules' order`() = runTest {
        val walkId = rules.saveRule(walk)
        val plainId = rules.saveRule(walk.copy(targetLabel = "Read", period = RulePeriod.Daily, repeat = null))
        log.quickLog(walkId)
        today = tuesday

        val units = evaluate.currentUnits(clock).first()
        assertThat(units.map { it.rule.id }).containsExactly(walkId, plainId).inOrder()
        val walkToday = units.first()
        assertThat(walkToday.rule.period).isEqualTo(RulePeriod.Daily)
        assertThat(walkToday.rule.repeat).isNull()
        assertThat(walkToday.window).isEqualTo(DateWindow(tuesday, tuesday))
        assertThat(walkToday.used).isEqualTo(0)
        assertThat(walkToday.status).isEqualTo(RuleStatus.ON_TRACK)
        assertThat(evaluate(clock).first().map { it.rule.id }).containsExactly(plainId) // unchanged
    }

    // ---- Reminder action ----

    @Test
    fun `logging from a reminder returns today's progress of a repeat-count goal`() = runTest {
        val fromNotification = LogFromNotificationUseCase(log, evaluate, TestNotificationLogRepository(), time)
        val waterId = rules.saveRule(water)
        val walkId = rules.saveRule(walk)
        repeat(4) { log.quickLog(waterId) } // Monday: 8 of 8
        log.quickLog(walkId)

        today = tuesday
        assertThat(fromNotification(waterId, "water|remind|$tuesday"))
            .isEqualTo("Water" to "Logged. 2 of 8 glasses.")
        assertThat(fromNotification(walkId, "walk|remind|$tuesday")).isEqualTo("Walk" to "Done. Nice work!")
        assertThat(fromNotification(walkId, "walk|remind|$tuesday|2")).isNull() // done today: nothing changes
        assertThat(amountOn(walkId, monday)).isEqualTo(1)
        assertThat(amountOn(walkId, tuesday)).isEqualTo(1)
    }

    @Test
    fun `a reminder's step that reaches today's amount says so`() = runTest {
        val fromNotification = LogFromNotificationUseCase(log, evaluate, TestNotificationLogRepository(), time)
        val waterId = rules.saveRule(water)
        today = tuesday
        repeat(3) { log.quickLog(waterId) } // 6 of 8 today

        assertThat(fromNotification(waterId, "water|remind|$tuesday"))
            .isEqualTo("Water" to "Logged. Goal reached: 8 of 8 glasses.")
    }
}
