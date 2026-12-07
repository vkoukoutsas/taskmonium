package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

class NotificationLogDataSourceTest {
    @get:Rule val tmp = TemporaryFolder()

    private val log = NotificationLogDataSource(
        PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob())) { tmp.newFile("n.preferences_pb") },
    )

    @Test
    fun `reminder keys are remembered and pruned after 40 days`() = runTest {
        val day = LocalDate.of(2026, 12, 2)
        log.markSent(listOf("a|remind|2026-12-02"), day)
        assertThat(log.sentKeys()).containsExactly("a|remind|2026-12-02")

        log.markSent(listOf("b|remind|2027-01-10"), day.plusDays(39))
        assertThat(log.sentKeys()).hasSize(2)
        log.markSent(listOf("b|remind|2027-01-12"), day.plusDays(41))
        assertThat(log.sentKeys()).containsExactly("b|remind|2027-01-10", "b|remind|2027-01-12")
    }

    @Test
    fun `yearly and long custom window alerts survive 40 days and prune after 370 days`() = runTest {
        val start = LocalDate.of(2026, 1, 1)
        log.markSent(listOf("yr|warn|2026-01-01", "custom|over|2026-01-01", "fit|reached|2026-01-01"), start)
        log.markSent(listOf("b|remind|2026-02-11"), start.plusDays(41))
        assertThat(log.sentKeys()).containsAtLeast(
            "yr|warn|2026-01-01",
            "custom|over|2026-01-01",
            "fit|reached|2026-01-01",
        )

        log.markSent(listOf("b|remind|2027-01-06"), start.plusDays(370))
        assertThat(log.sentKeys()).contains("yr|warn|2026-01-01")

        log.markSent(listOf("b|remind|2027-01-07"), start.plusDays(371))
        assertThat(log.sentKeys()).doesNotContain("yr|warn|2026-01-01")
        assertThat(log.sentKeys()).doesNotContain("custom|over|2026-01-01")
        assertThat(log.sentKeys()).doesNotContain("fit|reached|2026-01-01")
    }

    @Test
    fun `overdue one-off keys are never pruned`() = runTest {
        val day = LocalDate.of(2026, 1, 1)
        log.markSent(listOf("once|overdue|2025-12-20"), day)
        log.markSent(listOf("b|remind|2027-06-01"), day.plusDays(500))
        assertThat(log.sentKeys()).containsExactly("once|overdue|2025-12-20", "b|remind|2027-06-01")
    }
}
