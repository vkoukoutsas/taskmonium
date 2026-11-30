package com.vkoukoutsas.taskmonium.core.data.ingest

import com.google.common.truth.Truth.assertThat
import org.junit.Ignore
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class UsageIngestorPolicyTest {
    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 11, 30)

    private fun at(date: LocalDate, hour: Int = 12) = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `first run backfills`() {
        assertThat(UsageIngestor.fromDay(null, today, zone))
            .isEqualTo(today.minusDays(UsageIngestor.INITIAL_BACKFILL_DAYS))
    }

    @Test
    fun `recent run recomputes from the day of the last run`() {
        assertThat(UsageIngestor.fromDay(at(today.minusDays(1), hour = 23), today, zone)).isEqualTo(today.minusDays(1))
        assertThat(UsageIngestor.fromDay(at(today), today, zone)).isEqualTo(today)
    }

    @Test
    fun `old run never recomputes the possibly purged day`() {
        val last = today.minusDays(UsageIngestor.SAFE_RECOMPUTE_DAYS + 2)
        assertThat(UsageIngestor.fromDay(at(last), today, zone)).isEqualTo(last.plusDays(1))
    }

    @Test
    fun `clock moved backwards is treated as today`() {
        assertThat(UsageIngestor.fromDay(at(today.plusDays(3)), today, zone)).isEqualTo(today)
    }

    @Test
    @Ignore("TODO(TRK-05): ingestor test with fake data sources: empty event log never deletes stored days")
    fun `empty event log does not wipe stored sessions`() = Unit
}
