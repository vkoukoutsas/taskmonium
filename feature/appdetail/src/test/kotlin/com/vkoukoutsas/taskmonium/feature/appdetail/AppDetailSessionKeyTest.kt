package com.vkoukoutsas.taskmonium.feature.appdetail

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import org.junit.Test
import java.time.LocalDate

/** REV-22: AppDetail session LazyColumn keys stay unique across multi-device collisions and reverse order once. */
class AppDetailSessionKeyTest {
    private val day = LocalDate.of(2026, 12, 7)

    @Test
    fun `empty sessions returns empty list`() {
        assertThat(keyedSessionsNewestFirst(emptyList())).isEmpty()
    }

    @Test
    fun `sessions are ordered newest first with composite keys`() {
        val first = UsageSession("com.example.chat", 1_000L, 2_000L, day)
        val second = UsageSession("com.example.chat", 5_000L, 9_000L, day)

        val keyed = keyedSessionsNewestFirst(listOf(first, second))

        assertThat(keyed.map { it.session }).containsExactly(second, first).inOrder()
        assertThat(keyed.map { it.key })
            .containsExactly("5000:com.example.chat", "1000:com.example.chat")
            .inOrder()
    }

    @Test
    fun `sessions with identical startMillis and packageName get distinct keys`() {
        val phoneA = UsageSession("com.example.chat", 1_000L, 2_000L, day)
        val phoneB = UsageSession("com.example.chat", 1_000L, 3_500L, day)
        val phoneC = UsageSession("com.example.chat", 1_000L, 4_000L, day)

        val keyed = keyedSessionsNewestFirst(listOf(phoneA, phoneB, phoneC))

        val keys = keyed.map { it.key }
        assertThat(keys).hasSize(3)
        assertThat(keys.toSet()).hasSize(3)
        assertThat(keys).containsExactly(
            "1000:com.example.chat:2",
            "1000:com.example.chat:1",
            "1000:com.example.chat",
        ).inOrder()
    }
}
