package com.vkoukoutsas.taskmonium.feature.settings

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.UsageRetention
import org.junit.Test

/** DATA-02: only a shorter window asks first; the texts say what goes and what stays. */
class RetentionRowTest {
    @Test
    fun `a shorter window is confirmed, a longer one is not`() {
        assertThat(deletesMore(UsageRetention.FOREVER, UsageRetention.ONE_YEAR)).isTrue()
        assertThat(deletesMore(UsageRetention.ONE_YEAR, UsageRetention.DAYS_90)).isTrue()
        assertThat(deletesMore(UsageRetention.DAYS_90, UsageRetention.ONE_YEAR)).isFalse()
        assertThat(deletesMore(UsageRetention.DAYS_90, UsageRetention.FOREVER)).isFalse()
        assertThat(deletesMore(UsageRetention.DAYS_90, UsageRetention.DAYS_90)).isFalse()
    }

    @Test
    fun `texts name the window`() {
        assertThat(retentionSummary(UsageRetention.FOREVER)).isEqualTo("Screen-time history is kept forever")
        assertThat(retentionSummary(UsageRetention.DAYS_90)).startsWith("Screen time older than 90 days")
        assertThat(retentionWarning(UsageRetention.ONE_YEAR)).contains("older than 365 days")
    }
}
