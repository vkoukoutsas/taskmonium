package com.vkoukoutsas.taskmonium.core.data.ingest

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class UsageIngestorPolicyTest {
    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 11, 30)
    private val now = at(today, hour = 12)

    private fun at(date: LocalDate, hour: Int = 12) = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun startOf(date: LocalDate) = at(date, hour = 0)

    private fun plan(
        lastIngestedAt: Long?,
        firstEventAt: Long,
        protectedUntil: Long? = null,
        latestStoredEnd: Long? = null,
    ) = UsageIngestor.plan(
        lastIngestedAt = lastIngestedAt,
        queryFrom = startOf(UsageIngestor.fromDay(lastIngestedAt, today, zone)),
        firstEventAt = firstEventAt,
        protectedUntil = protectedUntil,
        latestStoredEnd = latestStoredEnd,
        now = now,
        today = today,
        zone = zone,
    )

    @Test
    fun `first run backfills`() {
        assertThat(UsageIngestor.fromDay(null, today, zone))
            .isEqualTo(today.minusDays(UsageIngestor.INITIAL_BACKFILL_DAYS))
    }

    @Test
    fun `queries from the day of the last run`() {
        assertThat(UsageIngestor.fromDay(at(today.minusDays(1), hour = 23), today, zone)).isEqualTo(today.minusDays(1))
        assertThat(UsageIngestor.fromDay(at(today), today, zone)).isEqualTo(today)
        val old = today.minusDays(UsageIngestor.SAFE_RECOMPUTE_DAYS + 2)
        assertThat(UsageIngestor.fromDay(at(old), today, zone)).isEqualTo(old)
    }

    @Test
    fun `clock moved backwards is treated as today`() {
        assertThat(UsageIngestor.fromDay(at(today.plusDays(3)), today, zone)).isEqualTo(today)
    }

    @Test
    fun `recent checkpoint trusts the log back to the start of the last run's day`() {
        val p = plan(lastIngestedAt = at(today.minusDays(1), hour = 23), firstEventAt = at(today.minusDays(1), 8))

        assertThat(p.trusted).isTrue()
        assertThat(p.sessionizeFrom).isEqualTo(startOf(today.minusDays(1)))
        assertThat(p.replaceFrom).isEqualTo(startOf(today.minusDays(1)))
    }

    @Test
    fun `stale checkpoint only replaces from the first event the OS still has`() {
        val last = today.minusDays(UsageIngestor.SAFE_RECOMPUTE_DAYS + 2)
        val firstEvent = at(last.plusDays(1), hour = 7) // the last-run day was purged
        val p = plan(lastIngestedAt = at(last), firstEventAt = firstEvent)

        assertThat(p.trusted).isFalse()
        assertThat(p.sessionizeFrom).isEqualTo(firstEvent)
        assertThat(p.replaceFrom).isEqualTo(firstEvent)
    }

    @Test
    fun `first run on an empty database starts at the first available event`() {
        val firstEvent = at(today.minusDays(6), hour = 9)
        val p = plan(lastIngestedAt = null, firstEventAt = firstEvent)

        assertThat(p.trusted).isFalse()
        assertThat(p.sessionizeFrom).isEqualTo(firstEvent)
        assertThat(p.replaceFrom).isEqualTo(firstEvent)
    }

    @Test
    fun `restored history without a checkpoint is only extended after its latest session`() {
        val restoredEnd = at(today, hour = 8)
        val p = plan(lastIngestedAt = null, firstEventAt = at(today, hour = 6), latestStoredEnd = restoredEnd)

        assertThat(p.sessionizeFrom).isEqualTo(at(today, hour = 6))
        assertThat(p.replaceFrom).isEqualTo(restoredEnd)
    }

    @Test
    fun `a protected floor wins over a trusted recompute`() {
        val floor = at(today, hour = 8)
        val p = plan(lastIngestedAt = at(today, hour = 9), firstEventAt = at(today, hour = 1), protectedUntil = floor)

        assertThat(p.trusted).isTrue()
        assertThat(p.sessionizeFrom).isEqualTo(startOf(today))
        assertThat(p.replaceFrom).isEqualTo(floor)
    }

    /**
     * RES-07 (1): the clock is set 5 days ahead, a run happens, then the clock is corrected. The run in the future is
     * untrusted, so its floor is the first event the OS returned (real time, not the future). After the correction
     * the checkpoint lies in the future: the run counts from today, is trusted, and recomputes today only.
     */
    @Test
    fun `a clock jump forward and back keeps history and recomputes only today`() {
        val ahead = today.plusDays(5)
        val lastRealRun = at(today.minusDays(1), hour = 22)
        val firstEvent = at(today.minusDays(1), hour = 7)
        val duringJump = UsageIngestor.plan(
            lastIngestedAt = lastRealRun,
            queryFrom = startOf(UsageIngestor.fromDay(lastRealRun, ahead, zone)),
            firstEventAt = firstEvent,
            protectedUntil = null,
            latestStoredEnd = null,
            now = at(ahead),
            today = ahead,
            zone = zone,
        )
        assertThat(duringJump.trusted).isFalse()
        assertThat(duringJump.replaceFrom).isEqualTo(firstEvent) // the floor it records: in the past, not ahead

        val corrected = plan(lastIngestedAt = at(ahead), firstEventAt = firstEvent, protectedUntil = firstEvent)
        assertThat(corrected.trusted).isTrue()
        assertThat(corrected.sessionizeFrom).isEqualTo(startOf(today))
        assertThat(corrected.replaceFrom).isEqualTo(startOf(today)) // earlier days stay as stored
    }

    /** RES-07 (2): after a zone change in either direction, the query still starts before the last run. */
    @Test
    fun `a zone change of a whole day never leaves a gap after the last run`() {
        val east = ZoneId.of("Etc/GMT-12") // UTC+12
        val west = ZoneId.of("Etc/GMT+12") // UTC-12
        val lastRun = at(today, hour = 11) // 23:00 in UTC+12, 23:00 the day before in UTC-12
        val now = at(today, hour = 12)
        listOf(east to west, west to east).forEach { (_, current) ->
            val localToday = java.time.Instant.ofEpochMilli(now).atZone(current).toLocalDate()
            val from = UsageIngestor.fromDay(lastRun, localToday, current)
            val queryFrom = from.atStartOfDay(current).toInstant().toEpochMilli()
            assertThat(queryFrom).isAtMost(lastRun)
            val p = UsageIngestor.plan(lastRun, queryFrom, lastRun, null, null, now, localToday, current)
            assertThat(p.trusted).isTrue()
            assertThat(p.replaceFrom).isAtMost(lastRun)
        }
    }

    @Test
    fun `cutoff never lies in the future`() {
        val p = plan(lastIngestedAt = null, firstEventAt = at(today, hour = 6), latestStoredEnd = at(today, hour = 20))

        assertThat(p.replaceFrom).isEqualTo(now)
    }
}
