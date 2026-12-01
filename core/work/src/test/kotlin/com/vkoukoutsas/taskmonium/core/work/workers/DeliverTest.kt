package com.vkoukoutsas.taskmonium.core.work.workers

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.domain.RuleNotification
import com.vkoukoutsas.taskmonium.core.domain.RuleNotificationKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test

/** RES-06: reminders are recorded before posting, limit warnings only after they were posted. */
class DeliverTest {
    private val reminder = note(1, RuleNotificationKind.GOAL_REMINDER)
    private val reached = note(2, RuleNotificationKind.GOAL_REACHED)
    private val limit = note(3, RuleNotificationKind.LIMIT_REACHED)
    private val marked = mutableListOf<List<RuleNotification>>()

    @Test
    fun `reminders are recorded before posting, limits after`() = runTest {
        val order = mutableListOf<String>()
        deliver(
            due = listOf(limit, reminder, reached),
            post = {
                order += "post"
                it
            },
            markPosted = {
                order += "mark ${it.map(RuleNotification::ruleId)}"
                marked += it
            },
        )
        assertThat(order).containsExactly("mark [1, 2]", "post", "mark [3]").inOrder()
    }

    @Test
    fun `a crash while posting keeps reminders recorded and limits pending`() = runTest {
        assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking {
                deliver(listOf(reminder, limit), post = { error("process died") }, markPosted = { marked += it })
            }
        }
        assertThat(marked.flatten()).containsExactly(reminder)
    }

    @Test
    fun `a limit that could not be posted is not recorded`() = runTest {
        deliver(listOf(limit), post = { emptyList() }, markPosted = { marked += it })
        assertThat(marked.flatten()).isEmpty()
    }

    private fun note(ruleId: Long, kind: RuleNotificationKind) =
        RuleNotification(ruleId = ruleId, kind = kind, title = "t", text = "x", keys = listOf("$ruleId|$kind"))
}
