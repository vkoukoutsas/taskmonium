package com.vkoukoutsas.taskmonium.core.datastore

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.LastSeenProgress
import org.junit.Test
import java.time.LocalDate

/** GOAL-17: the stored text round-trips; anything unreadable is "never seen". */
class GoalSeenDataSourceTest {
    @Test
    fun `round-trips with and without a window`() {
        val seen = LastSeenProgress("uid-1", LocalDate.of(2026, 12, 7), 1_200)
        assertThat(GoalSeenDataSource.decode(GoalSeenDataSource.encode(seen))).isEqualTo(seen)
        val noWindow = seen.copy(windowStart = null)
        assertThat(GoalSeenDataSource.decode(GoalSeenDataSource.encode(noWindow))).isEqualTo(noWindow)
    }

    @Test
    fun `unreadable text is never seen`() {
        listOf(null, "", "uid", "|1|2", "uid|x|y", "a|b|c|d").forEach {
            assertThat(GoalSeenDataSource.decode(it)).isNull()
        }
    }
}
