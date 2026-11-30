package com.vkoukoutsas.taskmonium.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate

class DailyUsageTest {
    @Test
    fun `totals sum all apps`() {
        val day = DailyUsage(
            date = LocalDate.of(2026, 11, 30),
            apps = listOf(
                AppUsage(TrackedApp("a", "A"), foregroundMillis = 60_000, sessionCount = 2, lastUsedAtMillis = 0),
                AppUsage(TrackedApp("b", "B"), foregroundMillis = 30_000, sessionCount = 1, lastUsedAtMillis = 0),
            ),
        )
        assertThat(day.totalForegroundMillis).isEqualTo(90_000)
        assertThat(day.totalSessions).isEqualTo(3)
    }

    @Test
    fun `rule progress fraction is used over limit`() {
        val rule = UsageRule(1, RuleTarget.TotalScreenTime, RuleType.LIMIT, minutesPerDay = 10)
        val progress = RuleProgress(rule, usedMillis = 5 * 60_000L, status = RuleStatus.ON_TRACK)
        assertThat(progress.fraction).isWithin(0.001f).of(0.5f)
    }
}
