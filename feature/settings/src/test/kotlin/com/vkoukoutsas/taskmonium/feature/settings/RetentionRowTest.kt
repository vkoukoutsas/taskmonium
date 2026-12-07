package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.UsageRetention
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** DATA-02: only a shorter window asks first; the texts say what goes and what stays. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RetentionRowTest {
    private val res: Resources get() = RuntimeEnvironment.getApplication().resources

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
        assertThat(retentionSummary(res, UsageRetention.FOREVER)).isEqualTo("Screen-time history is kept forever")
        assertThat(retentionSummary(res, UsageRetention.DAYS_90)).startsWith("Screen time older than 90 days")
        assertThat(retentionWarning(res, UsageRetention.ONE_YEAR)).contains("older than 365 days")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek texts name the window`() {
        assertThat(retentionSummary(res, UsageRetention.DAYS_90)).contains("90 ημέρες")
        assertThat(res.getString(retentionLabel(UsageRetention.ONE_YEAR))).isEqualTo("1 έτος")
    }
}
