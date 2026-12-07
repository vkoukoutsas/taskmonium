package com.vkoukoutsas.taskmonium.feature.today

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TotalDetailTest {
    @Test
    fun `unlocks join the detail once any are recorded`() {
        assertThat(totalDetail(1, 3, null)).isEqualTo("1 app · 3 opens")
        assertThat(totalDetail(4, 12, 0)).isEqualTo("4 apps · 12 opens")
        assertThat(totalDetail(4, 12, 1)).isEqualTo("4 apps · 12 opens · 1 unlock")
        assertThat(totalDetail(4, 12, 40)).isEqualTo("4 apps · 12 opens · 40 unlocks")
    }
}
