package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** UX-25 C: the tile grid falls back to one column at a large font size. */
class GoalTilesLayoutTest {
    @Test
    fun `two columns up to 130 percent, one from 150 percent`() {
        assertThat(tileColumns(1.0f)).isEqualTo(2)
        assertThat(tileColumns(1.3f)).isEqualTo(2)
        assertThat(tileColumns(1.5f)).isEqualTo(1)
        assertThat(tileColumns(2.0f)).isEqualTo(1)
    }
}
