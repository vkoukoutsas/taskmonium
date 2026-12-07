package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import org.junit.Test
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
    ) = LimitHitPredictor.delayMillis(items.toList(), front, category, sent)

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
}
