package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RepeatProgress
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.model.unitCopy
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** GOAL-06b: when the app in front crosses its limit's next threshold. */
class LimitHitPredictorTest {
    private val today = LocalDate.of(2026, 12, 7)
    private val min = 60_000L
    private val youtube = UsageRule(1, RuleTarget.App("yt"), RuleType.LIMIT, 60, uid = "yt-limit")

    private fun item(rule: UsageRule, usedMinutes: Int, status: RuleStatus = RuleStatus.ON_TRACK) =
        RuleProgressItem(RuleProgress(rule, usedMinutes * min, status, DateWindow(today, today)), RuleTargetInfo("x"))

    private fun delay(
        vararg items: RuleProgressItem,
        front: String = "yt",
        category: Long? = null,
        sent: Set<String> = emptySet(),
        isExcluded: Boolean = false,
    ) = LimitHitPredictor.delayMillis(items.toList(), front, category, sent, isExcluded)

    @Test
    fun `the warning first, then the limit`() {
        assertThat(delay(item(youtube, 40))).isEqualTo(8 * min) // 80 % of 60 = 48
        val warned = setOf("yt-limit|warn|$today")
        assertThat(delay(item(youtube, 50, RuleStatus.WARNING), sent = warned)).isEqualTo(10 * min)
        // Past 80 % but the warning was not sent yet (the check is about to send it): the next one is 100 %.
        assertThat(delay(item(youtube, 50, RuleStatus.WARNING))).isEqualTo(10 * min)
        assertThat(delay(item(youtube, 61, RuleStatus.EXCEEDED))).isNull()
        assertThat(delay(item(youtube, 50), sent = setOf("yt-limit|over|$today"))).isNull()
    }

    @Test
    fun `only limits the app in front counts toward, the soonest wins`() {
        val social = UsageRule(2, RuleTarget.CategoryTarget(3), RuleType.LIMIT, 30, uid = "social")
        val total = UsageRule(3, RuleTarget.TotalScreenTime, RuleType.LIMIT, 240, uid = "total")
        val goal = UsageRule(4, RuleTarget.App("yt"), RuleType.MIN_GOAL, 10, uid = "goal")
        val stayUnder = youtube.copy(id = 5, uid = "under", type = RuleType.MAX_GOAL)

        assertThat(delay(item(social, 20), item(total, 100), front = "yt", category = 3)).isEqualTo(4 * min)
        assertThat(delay(item(social, 20), item(total, 100), front = "yt", category = null)).isEqualTo(92 * min)
        assertThat(delay(item(youtube, 10), front = "maps")).isNull()
        assertThat(delay(item(goal, 1), item(stayUnder, 1))).isNull()
        assertThat(delay(item(youtube.copy(enabled = false), 10, RuleStatus.PAUSED))).isNull()
    }

    @Test
    fun `the app in front is the one whose session the refresh closed at now`() {
        val now = 10 * min
        val sessions = listOf(
            UsageSession("maps", 0, 2 * min, today),
            UsageSession("yt", 3 * min, now - 5_000, today),
        )
        assertThat(LimitHitPredictor.frontApp(sessions, now)).isEqualTo("yt")
        assertThat(LimitHitPredictor.frontApp(sessions.take(1), now)).isNull()
    }

    @Test
    fun `repeat-count limit uses today's unit window for sent keys and skips inactive days`() {
        val weekStart = today.minusDays(2) // Dec 5 (while today is Dec 7)
        val weekWindow = DateWindow(weekStart, weekStart.plusDays(6))
        val repeatRule = youtube.copy(
            period = RulePeriod.Weekly,
            activeDays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
            repeat = RuleRepeat(RepeatUnit.DAY, 2),
        )
        val unitProgress = RuleProgress(
            repeatRule.unitCopy(),
            used = 50 * min,
            status = RuleStatus.WARNING,
            window = DateWindow(today, today),
        )
        val activeItem = RuleProgressItem(
            RuleProgress(
                repeatRule,
                used = 50 * min,
                status = RuleStatus.ON_TRACK,
                window = weekWindow,
                repeat = RepeatProgress(RepeatUnit.DAY, done = 0, count = 2, left = 2, current = unitProgress),
            ),
            RuleTargetInfo("YouTube"),
        )
        assertThat(delay(activeItem, sent = setOf("yt-limit|warn|$today"))).isEqualTo(10 * min)
        assertThat(delay(activeItem, sent = setOf("yt-limit|over|$today"))).isNull()
        // Week-start key must not suppress today's unit prediction.
        val unwarnedToday = activeItem.copy(
            progress = activeItem.progress.copy(
                used = 40 * min,
                repeat = activeItem.progress.repeat!!.copy(
                    current = unitProgress.copy(used = 40 * min, status = RuleStatus.ON_TRACK),
                ),
            ),
        )
        assertThat(delay(unwarnedToday, sent = setOf("yt-limit|warn|$weekStart"))).isEqualTo(8 * min)

        // Inactive weekday: repeat.current == null -> skipped.
        val inactiveItem = RuleProgressItem(
            RuleProgress(
                repeatRule,
                used = 0,
                status = RuleStatus.ON_TRACK,
                window = weekWindow,
                repeat = RepeatProgress(RepeatUnit.DAY, done = 0, count = 2, left = 2, current = null),
            ),
            RuleTargetInfo("YouTube"),
        )
        assertThat(delay(inactiveItem)).isNull()
    }

    @Test
    fun `excluded apps do not trigger limit predictions`() {
        val total = UsageRule(3, RuleTarget.TotalScreenTime, RuleType.LIMIT, 240, uid = "total")
        assertThat(delay(item(youtube, 40), item(total, 100), isExcluded = true)).isNull()
    }
}
