package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class RuleNotificationPlannerTest {
    private val today = LocalDate.of(2026, 12, 2) // Wednesday
    private val goal = UsageRule(1, RuleTarget.CategoryTarget(2), RuleType.MIN_GOAL, 120, uid = "goal-uid")
    private val reminderAt = RuleNotificationPlanner.reminderTime(goal.uid, today)

    private fun item(
        rule: UsageRule,
        usedMinutes: Int,
        status: RuleStatus,
        window: DateWindow? = DateWindow(today, today),
        daysLeft: Int = 1,
        name: String = "German learning",
    ) = RuleProgressItem(
        RuleProgress(rule, usedMinutes * 60_000L, status, window, daysLeft),
        RuleTargetInfo(name),
    )

    private fun plan(vararg items: RuleProgressItem, at: LocalTime = reminderAt, sent: Set<String> = emptySet()) =
        RuleNotificationPlanner.plan(items.toList(), LocalDateTime.of(today, at), sent)

    // ---- Goal reminders ----

    @Test
    fun `the reminder time is random between 10 30 and 18 30, fixed for a rule and day`() {
        val times = (0L until 200L).map { RuleNotificationPlanner.reminderTime("goal-uid", today.plusDays(it)) }
        assertThat(times.all { !it.isBefore(LocalTime.of(10, 30)) && !it.isAfter(LocalTime.of(18, 30)) }).isTrue()
        assertThat(times.toSet().size).isGreaterThan(50) // spread over the day, not one fixed time
        assertThat(RuleNotificationPlanner.reminderTime("goal-uid", today)).isEqualTo(reminderAt)
        assertThat(RuleNotificationPlanner.reminderTime("other-uid", today)).isNotNull()
    }

    @Test
    fun `nothing before the day's reminder time, one reminder from then until 19 30`() {
        val pending = item(goal, 0, RuleStatus.ON_TRACK)
        assertThat(plan(pending, at = reminderAt.minusMinutes(1))).isEmpty()
        val due = plan(pending, at = reminderAt).single()
        assertThat(due.kind).isEqualTo(RuleNotificationKind.GOAL_REMINDER)
        assertThat(due.keys).containsExactly("goal-uid|remind|$today")
        assertThat(plan(pending, at = LocalTime.of(19, 15))).hasSize(1) // a late background check still sends
        assertThat(plan(pending, at = LocalTime.of(19, 30))).isEmpty()
        assertThat(plan(pending, sent = due.keys.toSet())).isEmpty() // once a day
    }

    @Test
    fun `not started and in progress read differently`() {
        val notStarted = plan(item(goal, 0, RuleStatus.ON_TRACK)).single()
        assertThat(notStarted.title).isEqualTo("Time for German learning")
        assertThat(notStarted.text).startsWith("You haven't started German learning today. Your goal is 2h 00m.")

        val inProgress = plan(item(goal, 75, RuleStatus.ON_TRACK)).single()
        assertThat(inProgress.title).isEqualTo("German learning: 1h 15m of 2h 00m")
        assertThat(inProgress.text).startsWith("Only 45m left to reach today's goal.")
    }

    @Test
    fun `reached, paused and inactive goals stay silent`() {
        assertThat(plan(item(goal, 130, RuleStatus.REACHED))).isEmpty()
        assertThat(plan(item(goal.copy(enabled = false), 0, RuleStatus.PAUSED, window = null))).isEmpty()
        assertThat(plan(item(goal, 0, RuleStatus.NOT_ACTIVE_TODAY))).isEmpty()
    }

    @Test
    fun `GOAL-08 a reached screen-time goal is celebrated once per window when the switch is on`() {
        val reached = item(goal, 130, RuleStatus.REACHED)
        val now = LocalDateTime.of(today, reminderAt)
        val note = RuleNotificationPlanner.plan(listOf(reached), now, emptySet(), celebrateGoals = true).single()
        assertThat(note.kind).isEqualTo(RuleNotificationKind.GOAL_REACHED)
        assertThat(note.title).isEqualTo("Goal reached: German learning")
        assertThat(note.text).isEqualTo("2h 10m today. Well done!")
        assertThat(note.keys).containsExactly("goal-uid|reached|$today")
        assertThat(RuleNotificationPlanner.plan(listOf(reached), now, note.keys.toSet(), celebrateGoals = true))
            .isEmpty()
        // A limit that is "reached" is never celebrated.
        val limit = item(goal.copy(type = RuleType.LIMIT), 130, RuleStatus.REACHED)
        assertThat(RuleNotificationPlanner.plan(listOf(limit), now, emptySet(), celebrateGoals = true)).isEmpty()
    }

    @Test
    fun `a weekly goal reminds daily with the pace for the rest of the week`() {
        val weekly = goal.copy(amount = 600, period = RulePeriod.Weekly)
        val window = DateWindow(today.minusDays(2), today.plusDays(4))
        val inProgress = plan(item(weekly, 100, RuleStatus.ON_TRACK, window, daysLeft = 5)).single()
        assertThat(inProgress.title).isEqualTo("German learning this week: 1h 40m of 10h 00m")
        assertThat(inProgress.text).startsWith("Only 8h 20m left, about 1h 40m a day for 5 days.")

        val notStarted = plan(item(weekly, 0, RuleStatus.ON_TRACK, window, daysLeft = 5)).single()
        assertThat(notStarted.text).startsWith("No German learning yet this week. Goal: 10h 00m, about 2h 00m a day")

        val lastDay = plan(item(weekly, 500, RuleStatus.ON_TRACK, window, daysLeft = 1)).single()
        assertThat(lastDay.text).startsWith("Only 1h 40m left, and today is the last day.")
    }

    // ---- Limits ----

    private val limit = UsageRule(7, RuleTarget.App("yt"), RuleType.LIMIT, 60, uid = "limit-uid")

    @Test
    fun `a limit warns once at 80 percent and once when reached, any time of day`() {
        val early = LocalTime.of(7, 0)
        val warning = plan(item(limit, 48, RuleStatus.WARNING, name = "YouTube"), at = early).single()
        assertThat(warning.kind).isEqualTo(RuleNotificationKind.LIMIT_WARNING)
        assertThat(warning.title).isEqualTo("YouTube: 48m of 1h 00m today")
        assertThat(warning.text).isEqualTo("12m left before your limit.")
        assertThat(plan(item(limit, 50, RuleStatus.WARNING), at = early, sent = warning.keys.toSet())).isEmpty()

        val reached = plan(item(limit, 65, RuleStatus.EXCEEDED, name = "YouTube"), sent = warning.keys.toSet()).single()
        assertThat(reached.kind).isEqualTo(RuleNotificationKind.LIMIT_REACHED)
        assertThat(reached.title).isEqualTo("Limit reached: YouTube")
        assertThat(reached.text).isEqualTo("1h 05m used today. Your limit is 1h 00m.")
        assertThat(plan(item(limit, 70, RuleStatus.EXCEEDED), sent = (warning.keys + reached.keys).toSet())).isEmpty()
    }

    @Test
    fun `crossing both thresholds between two checks sends only limit reached and marks both`() {
        val reached = plan(item(limit, 61, RuleStatus.EXCEEDED)).single()
        assertThat(reached.kind).isEqualTo(RuleNotificationKind.LIMIT_REACHED)
        assertThat(reached.keys).containsExactly("limit-uid|over|$today", "limit-uid|warn|$today")
    }

    @Test
    fun `a weekly limit notifies once per week, stay-under goals never`() {
        val weekly = limit.copy(amount = 600, period = RulePeriod.Weekly)
        val monday = today.minusDays(2)
        val warning = plan(item(weekly, 500, RuleStatus.WARNING, DateWindow(monday, monday.plusDays(6)))).single()
        assertThat(warning.keys).containsExactly("limit-uid|warn|$monday")
        assertThat(warning.title).endsWith("this week")

        val soft = limit.copy(type = RuleType.MAX_GOAL)
        assertThat(plan(item(soft, 70, RuleStatus.EXCEEDED))).isEmpty()
    }

    @Test
    fun `notification ids are stable per rule and kind`() {
        val reminder = plan(item(goal, 0, RuleStatus.ON_TRACK)).single()
        val warning = plan(item(limit, 50, RuleStatus.WARNING)).single()
        assertThat(reminder.notificationId).isEqualTo(1 * 4 + 2)
        assertThat(warning.notificationId).isEqualTo(7 * 4 + 0)
    }
}
