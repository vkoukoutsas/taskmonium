package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.random.Random

/**
 * GOAL-18 / GOAL-19 / REV-05: the goal-history cursor only moves forward, atomically; a recalculation is
 * remembered.
 */
class GoalResultsDataSourceTest {
    @get:Rule val tmp = TemporaryFolder()

    private val source = GoalResultsDataSource(
        PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob())) { tmp.newFile("g.preferences_pb") },
    )

    @Test
    fun `the cursor only moves forward`() = runTest {
        assertThat(source.finalThroughDay.first()).isNull()
        source.advanceFinalThroughDay(10)
        source.advanceFinalThroughDay(8)
        assertThat(source.finalThroughDay.first()).isEqualTo(10)
        source.advanceFinalThroughDay(12)
        assertThat(source.finalThroughDay.first()).isEqualTo(12)
    }

    @Test
    fun `concurrent advances each read and write in one edit, so the latest day wins`() = runTest {
        (1L..DAYS).shuffled(Random(SEED)).map { day -> async { source.advanceFinalThroughDay(day) } }.awaitAll()

        assertThat(source.finalThroughDay.first()).isEqualTo(DAYS)
    }

    @Test
    fun `a recalculation forgets the cursor and stays marked until it is finished`() = runTest {
        source.advanceFinalThroughDay(10)
        assertThat(source.recalculating.first()).isFalse()

        source.startRecalculation()
        assertThat(source.finalThroughDay.first()).isNull()
        assertThat(source.recalculating.first()).isTrue()

        source.advanceFinalThroughDay(3) // a first batch, then the app is stopped: still marked
        assertThat(source.finalThroughDay.first()).isEqualTo(3)
        assertThat(source.recalculating.first()).isTrue()

        source.finishRecalculation()
        assertThat(source.recalculating.first()).isFalse()
        assertThat(source.finalThroughDay.first()).isEqualTo(3)
    }

    private companion object {
        const val DAYS = 50L
        const val SEED = 7
    }
}
