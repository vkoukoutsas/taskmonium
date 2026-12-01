package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import org.junit.Test
import java.time.DayOfWeek
import java.util.Locale

/** Direction C (D-5): the editor's summary line and when "More options" starts open. */
class EditorSummaryTest {
    private val limit = RuleForm(RuleTarget.TotalScreenTime, RuleType.LIMIT, amount = 60)

    @Test
    fun `an alerting at-most goal names its alerts`() {
        assertThat(editorSummary(limit, Locale.US)).contains("alerts at 80 % and 100 %")
        assertThat(editorSummary(limit.copy(type = RuleType.MAX_GOAL), Locale.US)).doesNotContain("alerts")
    }

    @Test
    fun `folded settings show in the summary and open More options`() {
        assertThat(usesMoreOptions(limit)).isFalse()
        val weekdays = limit.copy(days = DayOfWeek.entries.take(5).toSet(), enabled = false)
        assertThat(usesMoreOptions(weekdays)).isTrue()
        val summary = editorSummary(weekdays, Locale.US)
        assertThat(summary).contains("only ")
        assertThat(summary).endsWith("paused")
    }
}
