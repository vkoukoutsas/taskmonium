package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Duration
import java.time.ZoneId

/** SYNC-01: a screen reads only what is older than its limit; forced reads and failures always go through. */
class RefreshCoordinatorTest {
    private val usage = TestUsageRepository()
    private val fitness = TestFitnessRepository()
    private val time = object : TimeSource {
        var now = START
        override fun nowMillis() = now
        override fun zone(): ZoneId = ZoneId.of("Europe/Berlin")
    }
    private val coordinator = RefreshCoordinator(usage, fitness, time)

    @Test
    fun `screen time is read on open only when the last read is older than two minutes`() = runTest {
        usage.setLastRefreshedAt(START - MINUTE) // the worker read a minute ago
        assertThat(coordinator.refreshUsage()).isEqualTo(IngestResult.NothingNew)
        assertThat(usage.refreshCount).isEqualTo(0)

        time.now = START + MINUTE
        coordinator.refreshUsage()
        assertThat(usage.refreshCount).isEqualTo(1)

        // The read just now counts even when it stored nothing (lastRefreshedAt does not move).
        time.now += MINUTE
        coordinator.refreshUsage()
        assertThat(usage.refreshCount).isEqualTo(1)
    }

    @Test
    fun `pull to refresh always reads`() = runTest {
        usage.setLastRefreshedAt(START)
        coordinator.refreshUsage(force = true)
        coordinator.refreshUsage(force = true)
        assertThat(usage.refreshCount).isEqualTo(2)
        coordinator.syncFitness(force = true)
        assertThat(fitness.syncCount).isEqualTo(1)
    }

    @Test
    fun `a failed read is tried again by the next caller`() = runTest {
        usage.refreshResult = IngestResult.Failed(IllegalStateException("boom"))
        coordinator.refreshUsage()
        coordinator.refreshUsage()
        assertThat(usage.refreshCount).isEqualTo(2)

        fitness.syncResult = FitnessSyncResult.RateLimited
        coordinator.syncFitness()
        coordinator.syncFitness()
        assertThat(fitness.syncCount).isEqualTo(2)
    }

    @Test
    fun `without usage access nothing is read and the caller learns it`() = runTest {
        usage.usageAccess = false
        assertThat(coordinator.refreshUsage(force = true)).isEqualTo(IngestResult.NoUsageAccess)
        assertThat(usage.refreshCount).isEqualTo(0)
    }

    @Test
    fun `Health Connect is read at most every half hour on open, using the stored last sync`() = runTest {
        fitness.updateStatus { it.copy(lastSyncAt = START - 10 * MINUTE) } // e.g. the background sync
        assertThat(coordinator.syncFitness()).isInstanceOf(FitnessSyncResult.Success::class.java)
        assertThat(fitness.syncCount).isEqualTo(0)
        assertThat(coordinator.fitnessFreshWithin(Duration.ofMinutes(15))).isTrue()

        time.now = START + 20 * MINUTE
        coordinator.syncFitness()
        assertThat(fitness.syncCount).isEqualTo(1)
        assertThat(coordinator.fitnessFreshWithin(Duration.ofMinutes(15))).isFalse()

        time.now += 29 * MINUTE
        coordinator.syncFitness()
        assertThat(fitness.syncCount).isEqualTo(1)
        coordinator.syncFitness(maxAge = Duration.ofMinutes(10))
        assertThat(fitness.syncCount).isEqualTo(2)
    }

    private companion object {
        const val MINUTE = 60_000L
        const val START = 1_764_680_400_000L // 2025-12-02 14:00 in Berlin
    }
}
