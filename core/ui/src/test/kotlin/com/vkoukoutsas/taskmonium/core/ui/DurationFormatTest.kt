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
    fun `tabular figures apply to the duration only, not the surrounding text`() {
        val text = formatDurationText(125 * 60_000L, prefix = "avg ", suffix = "/day")

        assertThat(text.text).isEqualTo("avg 2h 05m/day")
        val tabular = text.spanStyles.single()
        assertThat(tabular.item.fontFeatureSettings).isEqualTo("tnum")
        assertThat(text.text.substring(tabular.start, tabular.end)).isEqualTo("2h 05m")
    }

    @Test
    fun `tabular duration without prefix or suffix covers the whole text`() {
        val text = formatDurationText(45 * 60_000L)

        assertThat(text.text).isEqualTo("45m")
        assertThat(text.spanStyles.single().let { it.start to it.end }).isEqualTo(0 to 3)
    }

    @Test
    fun `formats spoken durations`() {
        assertThat(formatDurationForAccessibility(61 * 60_000L)).isEqualTo("1 hour 1 minute")
        assertThat(formatDurationForAccessibility(120 * 60_000L)).isEqualTo("2 hours")
        assertThat(formatDurationForAccessibility(0)).isEqualTo("0 minutes")
    }
}
