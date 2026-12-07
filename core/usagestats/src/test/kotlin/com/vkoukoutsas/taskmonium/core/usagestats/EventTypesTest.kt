package com.vkoukoutsas.taskmonium.core.usagestats

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** TRK-08: the OS filter asks for exactly the event types ingestion reads. */
class EventTypesTest {
    @Test
    fun `the filter covers every raw event type and nothing else`() {
        val mapped = RAW_EVENT_TYPES.map { it.toRawType() }
        assertThat(mapped).doesNotContain(null)
        assertThat(mapped.toSet()).containsExactlyElementsIn(RawEventType.entries)
        assertThat(RAW_EVENT_TYPES.distinct()).hasSize(RAW_EVENT_TYPES.size)
    }
}
