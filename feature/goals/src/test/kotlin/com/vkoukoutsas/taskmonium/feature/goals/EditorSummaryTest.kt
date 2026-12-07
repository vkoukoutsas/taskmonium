package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.util.Locale

/** Direction C (D-5): the editor's summary line and when "More options" starts open. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EditorSummaryTest {
    private val res get() = RuntimeEnvironment.getApplication().resources
    private val limit = RuleForm(RuleTarget.TotalScreenTime, RuleType.LIMIT, amount = 60)

    @Test
    fun `an alerting at-most goal names its alerts`() {
        assertThat(editorSummary(res, limit, Locale.US)).contains("alerts at 80 % and 100 %")
        assertThat(editorSummary(res, limit.copy(type = RuleType.MAX_GOAL), Locale.US)).doesNotContain("alerts")
    }

    @Test
    fun `folded settings show in the summary and open More options`() {
        assertThat(usesMoreOptions(limit)).isFalse()
        val weekdays = limit.copy(days = DayOfWeek.entries.take(5).toSet(), enabled = false)
        assertThat(usesMoreOptions(weekdays)).isTrue()
        val summary = editorSummary(res, weekdays, Locale.US)
        assertThat(summary).contains("only ")
        assertThat(summary).endsWith("paused")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek summary includes localized alert and paused labels`() {
        val paused = limit.copy(days = DayOfWeek.entries.take(5).toSet(), enabled = false)
        val summary = editorSummary(res, paused, Locale.forLanguageTag("el-GR"))
        assertThat(summary).contains("ειδοποιήσεις στο 80 % και 100 %")
        assertThat(summary).endsWith("σε παύση")
    }
}
