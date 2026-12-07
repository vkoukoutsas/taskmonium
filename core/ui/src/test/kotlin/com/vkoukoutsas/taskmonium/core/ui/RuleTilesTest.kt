package com.vkoukoutsas.taskmonium.core.ui

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import org.junit.Test

class RuleTilesTest {
    private val steps = UsageRule(1, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 800)
    private val limit = UsageRule(2, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60)

    @Test
    fun `goal tiles say what is left to do, limits what is left to use`() {
        assertThat(tileStatusText(RuleProgress(steps, 35, RuleStatus.ON_TRACK))).isEqualTo("765 steps to go")
        assertThat(tileStatusText(RuleProgress(limit, 20 * MINUTE, RuleStatus.ON_TRACK))).isEqualTo("40m left")
        assertThat(tileStatusText(RuleProgress(limit, 72 * MINUTE, RuleStatus.EXCEEDED))).isEqualTo("Over by 12m")
        assertThat(tileStatusText(RuleProgress(steps, 900, RuleStatus.REACHED))).isEqualTo("Reached")
    }

    @Test
    fun `no data is never shown as zero`() {
        val progress = RuleProgress(steps, 0, RuleStatus.ON_TRACK, hasData = false)
        assertThat(tileStatusText(progress)).isEqualTo("No data yet")
        assertThat(tileDescription(progress, "Steps")).isEqualTo("Steps goal, No data yet")
    }

    @Test
    fun `one spoken summary per tile`() {
        assertThat(tileDescription(RuleProgress(steps, 35, RuleStatus.ON_TRACK), "Steps"))
            .isEqualTo("Steps goal, 35 steps of 800 steps, 765 steps to go")
        assertThat(tileDescription(RuleProgress(steps, 35, RuleStatus.PAUSED), "Steps"))
            .isEqualTo("Steps goal, Paused")
    }

    /** GOAL-17: the gain is the end of the arc, capped at the full ring like the progress. */
    @Test
    fun `the gain arc covers what was added since`() {
        assertThat(gainSweep(RuleProgress(steps, 400, RuleStatus.ON_TRACK), 200)).isWithin(0.01f).of(90f)
        // 600 → 1,000 of 800: only the part up to the full ring (600 → 800) is drawn.
        assertThat(gainSweep(RuleProgress(steps, 1_000, RuleStatus.REACHED), 400)).isWithin(0.01f).of(90f)
        assertThat(gainSweep(RuleProgress(steps, 400, RuleStatus.ON_TRACK), null)).isEqualTo(0f)
        assertThat(
            gainText(RuleProgress(steps, 400, RuleStatus.ON_TRACK), 1_200),
        ).isEqualTo("+1,200 since you last looked")
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
