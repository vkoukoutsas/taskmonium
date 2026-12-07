package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestNotificationLogRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestRuleResultRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** CUS-04 / CUS-08 / CUS-09: custom goals evaluated, logged by hand, reminded and logged from a notification. */
class CustomGoalsTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 2) // Wednesday
    private val rules = TestUsageRuleRepository()
    private val entries = TestGoalEntryRepository()
    private val userData = TestUserDataRepository()
    private val time = object : TimeSource {
        override fun nowMillis() = today.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        override fun zone(): ZoneId = this@CustomGoalsTest.zone
    }
    private val clock get() = ClockSnapshot(time.nowMillis(), zone)
    private val evaluate = EvaluateCustomGoalsUseCase(entries, rules, userData)
    private val log = LogCustomGoalUseCase(entries, rules, userData, time)
    private val usage = TestUsageRepository()
    private val observe = ObserveRuleProgressUseCase(
        EvaluateUsageRulesUseCase(usage, rules, userData, TestTrackingPolicyRepository()),
        EvaluateFitnessRulesUseCase(TestFitnessRepository(), rules, userData),
        evaluate,
        TestAppRepository(),
        TestCategoryRepository(),
        TestRuleResultRepository(),
    )

    private val vitamin = UsageRule(
        0,
        RuleTarget.Custom(icon = "💊"),
        RuleType.MIN_GOAL,
        1,
        targetLabel = "Vitamin D",
    )
    private val water = UsageRule(
        0,
        RuleTarget.Custom(CustomKind.AMOUNT, unit = "glasses", step = 2),
        RuleType.MIN_GOAL,
        8,
        targetLabel = "Water",
    )

    private suspend fun progress(id: Long): RuleProgress = evaluate(clock).first().single { it.rule.id == id }

    // ---- Evaluation ----

    @Test
    fun `entries in the window count, nothing logged is a real zero, archived goals are left out`() = runTest {
        val vitaminId = rules.saveRule(vitamin)
        val waterId = rules.saveRule(water)
        val archived = rules.saveRule(vitamin.copy(targetLabel = "Old"))
        rules.setArchived(archived, 1L)

        assertThat(progress(vitaminId).status).isEqualTo(RuleStatus.ON_TRACK)
        assertThat(progress(vitaminId).used).isEqualTo(0)
        assertThat(progress(vitaminId).hasData).isTrue()

        entries.log("uid-$waterId", today.minusDays(1), 5, 0) // yesterday: another daily window
        entries.log("uid-$waterId", today, 3, 0)
        entries.log("uid-$vitaminId", today, 1, 0)

        assertThat(progress(waterId).used).isEqualTo(3)
        assertThat(progress(waterId).lastEntryDay).isEqualTo(today)
        assertThat(progress(vitaminId).status).isEqualTo(RuleStatus.REACHED)
        assertThat(evaluate(clock).first().map { it.rule.id }).doesNotContain(archived)
    }

    @Test
    fun `a one-off goal sums everything since its start and is overdue after its due day`() = runTest {
        val start = today.minusDays(10)
        val books = rules.saveRule(
            water.copy(targetLabel = "Books", amount = 3, period = RulePeriod.Once(start, due = today.minusDays(1))),
        )
        entries.log("uid-$books", start.plusDays(1), 1, 0)
        entries.log("uid-$books", today, 1, 0)

        val overdue = progress(books)
        assertThat(overdue.window).isEqualTo(DateWindow(start, today)) // grows until done
        assertThat(overdue.used).isEqualTo(2)
        assertThat(overdue.status).isEqualTo(RuleStatus.OVERDUE)

        entries.log("uid-$books", today, 1, 0)
        assertThat(progress(books).status).isEqualTo(RuleStatus.REACHED)
    }

    @Test
    fun `a one-off goal before its start is not active`() = runTest {
        val id = rules.saveRule(vitamin.copy(period = RulePeriod.Once(today.plusDays(2))))
        assertThat(progress(id).status).isEqualTo(RuleStatus.NOT_ACTIVE_TODAY)
        assertThat(progress(id).window).isNull()
    }

    // ---- Logging ----

    @Test
    fun `the quick button ticks a done-or-not goal and a second tap unticks it`() = runTest {
        val id = rules.saveRule(vitamin)
        val added = log.quickLog(id)
        assertThat(added).isInstanceOf(QuickLogResult.Added::class.java)
        assertThat(progress(id).status).isEqualTo(RuleStatus.REACHED)

        val removed = log.quickLog(id)
        assertThat(removed).isInstanceOf(QuickLogResult.Removed::class.java)
        assertThat(progress(id).used).isEqualTo(0)

        log.undo(removed!!) // the snackbar's Undo puts it back
        assertThat(progress(id).status).isEqualTo(RuleStatus.REACHED)
    }

    @Test
    fun `the notification action never unticks a done goal`() = runTest {
        val id = rules.saveRule(vitamin)
        assertThat(log.quickLog(id, uncheck = false)).isNotNull()
        assertThat(log.quickLog(id, uncheck = false)).isNull()
        assertThat(progress(id).used).isEqualTo(1)
    }

    @Test
    fun `an amount goal adds its step, and undo, minus and set amount change the day`() = runTest {
        val id = rules.saveRule(water)
        val first = log.quickLog(id)!!
        log.quickLog(id)
        assertThat(progress(id).used).isEqualTo(4)

        log.undo(first)
        assertThat(progress(id).used).isEqualTo(2)

        log.removeLatest(id)
        assertThat(progress(id).used).isEqualTo(0)

        log.setDayTotal(id, 6)
        assertThat(progress(id).used).isEqualTo(6)
        assertThat(entries.current().filter { it.day == today }.sumOf { it.amount }).isEqualTo(6)
    }

    @Test
    fun `nothing is logged for a future day or a rule that is not a custom goal`() = runTest {
        val id = rules.saveRule(water)
        val screen = rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60))
        assertThat(log.quickLog(screen)).isNull()
        val failure = runCatching { log.log(id, 1, today.plusDays(1)) }.exceptionOrNull()
        assertThat(failure).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(log.log(id, 1, today.minusDays(1))?.day).isEqualTo(today.minusDays(1))
    }

    @Test
    fun `logging from the notification returns the replacement text`() = runTest {
        val fromNotification = LogFromNotificationUseCase(log, evaluate, TestNotificationLogRepository(), time)
        val vitaminId = rules.saveRule(vitamin)
        val waterId = rules.saveRule(water)

        assertThat(fromNotification(vitaminId, "vit|remind|1")).isEqualTo("Vitamin D" to "Done. Nice work!")
        assertThat(fromNotification(vitaminId, "vit|remind|2")).isNull() // already done: nothing changes
        assertThat(fromNotification(waterId, "water|remind|1")).isEqualTo("Water" to "Logged. 2 of 8 glasses.")
    }

    /** ARCH-08: the same reminder's button logs once, also when tapped again after a process restart. */
    @Test
    fun `a reminder's button logs once even across process restarts`() = runTest {
        val notificationLog = TestNotificationLogRepository()
        val waterId = rules.saveRule(water)
        val first = LogFromNotificationUseCase(log, evaluate, notificationLog, time)
        assertThat(first(waterId, "water|remind|1")).isNotNull()

        val afterRestart = LogFromNotificationUseCase(log, evaluate, notificationLog, time)
        assertThat(afterRestart.isHandled("water|remind|1")).isTrue()
        assertThat(afterRestart(waterId, "water|remind|1")).isNull()
        assertThat(progress(waterId).used).isEqualTo(2) // one step of 2, not two
    }

    // ---- Reminders ----

    private fun item(
        rule: UsageRule,
        used: Long,
        status: RuleStatus,
        window: DateWindow? = DateWindow(today, today),
        name: String = "Vitamin D",
    ) = RuleProgressItem(RuleProgress(rule, used, status, window), RuleTargetInfo(name))

    private fun plan(item: RuleProgressItem, at: LocalTime, sent: Set<String> = emptySet()) =
        RuleNotificationPlanner.plan(listOf(item), LocalDateTime.of(today, at), sent)

    private val reminded = vitamin.copy(id = 7, uid = "vit", reminderMinute = 8 * 60)

    @Test
    fun `a set reminder time is due from that time for an hour, once a day, with a Done action`() {
        val pending = item(reminded, 0, RuleStatus.ON_TRACK)
        assertThat(plan(pending, LocalTime.of(7, 59))).isEmpty()
        val due = plan(pending, LocalTime.of(8, 10)).single()
        assertThat(due.domain).isEqualTo(TrackingDomain.CUSTOM)
        assertThat(due.title).isEqualTo("Time for Vitamin D")
        assertThat(due.text).isEqualTo("Not done today yet.")
        assertThat(due.quickAction).isEqualTo("Done")
        assertThat(due.keys).containsExactly("vit|remind|$today")
        assertThat(plan(pending, LocalTime.of(9, 0))).isEmpty() // an hour later it's too late
        assertThat(plan(pending, LocalTime.of(8, 30), sent = due.keys.toSet())).isEmpty()
    }

    @Test
    fun `no reminder when off, reached, or for a stay-under goal`() {
        val at = LocalTime.of(8, 15)
        assertThat(plan(item(reminded.copy(reminderMinute = null), 0, RuleStatus.ON_TRACK), at)).isEmpty()
        assertThat(plan(item(reminded, 1, RuleStatus.REACHED), at)).isEmpty()
        val coffee = reminded.copy(type = RuleType.MAX_GOAL, amount = 3)
        assertThat(plan(item(coffee, 0, RuleStatus.ON_TRACK), at)).isEmpty()
    }

    @Test
    fun `any time uses the shared random time until 19 30`() {
        val anyTime = reminded.copy(reminderMinute = UsageRule.REMINDER_ANY_TIME)
        val from = RuleNotificationPlanner.reminderTime("vit", today)
        val pending = item(anyTime, 0, RuleStatus.ON_TRACK)
        assertThat(plan(pending, from.minusMinutes(1))).isEmpty()
        assertThat(plan(pending, from)).hasSize(1)
        assertThat(plan(pending, LocalTime.of(19, 30))).isEmpty()
    }

    @Test
    fun `an amount goal's reminder says how far along it is and offers its step`() {
        val glasses = water.copy(id = 8, uid = "water", reminderMinute = 8 * 60)
        val due = plan(item(glasses, 5, RuleStatus.ON_TRACK, name = "Water"), LocalTime.of(8, 0)).single()
        assertThat(due.title).isEqualTo("Water: 5 of 8 glasses")
        assertThat(due.text).isEqualTo("3 glasses to go today.")
        assertThat(due.quickAction).isEqualTo("+2 glasses")
    }

    @Test
    fun `a one-off goal reminds the day before and on its due day, then once as overdue`() {
        val due = today.plusDays(2)
        val oneOff = reminded.copy(period = RulePeriod.Once(today.minusDays(5), due))
        val window = DateWindow(today.minusDays(5), due)
        assertThat(plan(item(oneOff, 0, RuleStatus.ON_TRACK, window), LocalTime.of(8, 0))).isEmpty()

        val dayBefore = oneOff.copy(period = RulePeriod.Once(today.minusDays(5), today.plusDays(1)))
        val reminder = plan(item(dayBefore, 0, RuleStatus.ON_TRACK, window), LocalTime.of(8, 0)).single()
        assertThat(reminder.text).isEqualTo("It's due tomorrow.")

        val late = oneOff.copy(period = RulePeriod.Once(today.minusDays(5), today.minusDays(1)))
        val overdue = plan(item(late, 0, RuleStatus.OVERDUE, DateWindow(today.minusDays(5), today)), LocalTime.of(8, 0))
            .single()
        assertThat(overdue.title).isEqualTo("Vitamin D is overdue")
        assertThat(overdue.keys).containsExactly("vit|overdue|${today.minusDays(1)}")
        val again = plan(
            item(late, 0, RuleStatus.OVERDUE, DateWindow(today.minusDays(5), today)),
            LocalTime.of(8, 0),
            sent = overdue.keys.toSet(),
        )
        assertThat(again).isEmpty()
    }
}
