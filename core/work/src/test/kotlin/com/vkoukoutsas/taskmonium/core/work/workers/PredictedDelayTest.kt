package com.vkoukoutsas.taskmonium.core.work.workers

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** GOAL-06b: a predicted check only when it comes before the next periodic one. */
class PredictedDelayTest {
    private val min = 60_000L

    @Test
    fun `a little after the crossing, never sooner than 30 s, none past the next period`() {
        assertThat(predictedDelay(null)).isNull()
        assertThat(predictedDelay(8 * min)).isEqualTo(8 * min + 20_000)
        assertThat(predictedDelay(1_000)).isEqualTo(30_000)
        assertThat(predictedDelay(15 * min)).isNull()
    }
}
