package com.vkoukoutsas.taskmonium.feature.today

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.OtherUsage
import com.vkoukoutsas.taskmonium.core.model.RetainedDailyTotal
import org.junit.Test
import java.time.LocalDate

class OtherUsageRowTest {
    private val day = LocalDate.of(2026, 12, 7)
    private val totals = listOf(RetainedDailyTotal("game", day, 80 * 60_000L), RetainedDailyTotal("chat", day, 60_000L))

    @Test
    fun `calendar periods show daily totals, rolling windows an approximate amount kept out of the total`() {
        val calendar = OtherUsage.of(totals)
        assertThat(otherAmountText(calendar)).doesNotContain("≈")
        assertThat(otherSupportingText(calendar)).isEqualTo("2 not-tracked apps · daily totals only")

        val rolling = OtherUsage.of(totals.take(1), isApproximate = true)
        assertThat(otherAmountText(rolling)).startsWith("≈ ")
        assertThat(otherSupportingText(rolling)).isEqualTo("1 not-tracked app · whole days, not in the total above")
    }
}
