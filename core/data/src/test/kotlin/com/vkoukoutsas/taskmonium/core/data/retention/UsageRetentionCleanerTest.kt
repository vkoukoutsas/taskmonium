package com.vkoukoutsas.taskmonium.core.data.retention

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.UsageRetention
import org.junit.Test
import java.time.LocalDate

/** DATA-02: the kept window counts today; "Forever" keeps everything. */
class UsageRetentionCleanerTest {
    private val today = LocalDate.of(2026, 12, 7)

    @Test
    fun `forever keeps every day`() {
        assertThat(UsageRetentionCleaner.firstKeptDay(UsageRetention.FOREVER, today)).isNull()
    }

    @Test
    fun `90 days keeps today and the 89 days before`() {
        val first = UsageRetentionCleaner.firstKeptDay(UsageRetention.DAYS_90, today)!!
        assertThat(first).isEqualTo(LocalDate.of(2026, 9, 9))
        assertThat(first.datesUntil(today.plusDays(1)).count()).isEqualTo(90)
    }

    @Test
    fun `one year keeps 365 days`() {
        assertThat(UsageRetentionCleaner.firstKeptDay(UsageRetention.ONE_YEAR, today))
            .isEqualTo(LocalDate.of(2025, 12, 8))
    }
}
