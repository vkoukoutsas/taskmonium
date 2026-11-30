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
    fun `keys are remembered and pruned after 40 days`() = runTest {
        val day = LocalDate.of(2026, 12, 2)
        log.markSent(listOf("a|warn|2026-12-02", "a|over|2026-12-02"), day)
        assertThat(log.sentKeys()).containsExactly("a|warn|2026-12-02", "a|over|2026-12-02")

        log.markSent(listOf("b|remind|2027-01-10"), day.plusDays(39))
        assertThat(log.sentKeys()).hasSize(3)
        log.markSent(listOf("b|remind|2027-01-12"), day.plusDays(41))
        assertThat(log.sentKeys()).containsExactly("b|remind|2027-01-10", "b|remind|2027-01-12")
    }
}
