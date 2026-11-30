package com.vkoukoutsas.taskmonium.core.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DurationFormatTest {
    @Test
    fun `formats compact durations`() {
        assertThat(formatDuration(0)).isEqualTo("0m")
        assertThat(formatDuration(30_000)).isEqualTo("<1m")
        assertThat(formatDuration(45 * 60_000L)).isEqualTo("45m")
        assertThat(formatDuration(125 * 60_000L)).isEqualTo("2h 05m")
    }

    @Test
    fun `formats spoken durations`() {
        assertThat(formatDurationForAccessibility(61 * 60_000L)).isEqualTo("1 hour 1 minute")
        assertThat(formatDurationForAccessibility(120 * 60_000L)).isEqualTo("2 hours")
        assertThat(formatDurationForAccessibility(0)).isEqualTo("0 minutes")
    }
}
