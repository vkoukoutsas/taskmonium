package com.vkoukoutsas.taskmonium.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

/** GOAL-17: a gain counts only for the same rule and window, and only when something was added. */
class LastSeenProgressTest {
    private val monday = LocalDate.of(2026, 12, 7)
    private val rule = UsageRule(1, RuleTarget.Custom(CustomKind.AMOUNT), RuleType.MIN_GOAL, 8, uid = "water")

    private fun progress(used: Long, first: LocalDate = monday) =
        RuleProgress(rule, used, RuleStatus.ON_TRACK, DateWindow(first, first))

    @Test
    fun `gain within the same window`() {
        val seen = LastSeenProgress.of(progress(2))
        assertThat(seen.gainOf(progress(5))).isEqualTo(3)
        assertThat(seen.gainOf(progress(2))).isNull()
        assertThat(seen.gainOf(progress(1))).isNull() // an entry was removed
    }

    @Test
    fun `no gain across windows or rules`() {
        val seen = LastSeenProgress.of(progress(2))
        assertThat(seen.gainOf(progress(5, monday.plusDays(1)))).isNull()
        assertThat(seen.copy(ruleUid = "other").gainOf(progress(5))).isNull()
    }
}
