package com.vkoukoutsas.taskmonium.core.work.workers

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.Duration

/** SYNC-01: the background reads are sparse; Health Connect is read only while the phone is idle. */
class SyncScheduleTest {
    @Test
    fun `screen time is copied in the background every six hours`() {
        val spec = UsageIngestionWorker.periodicRequest().workSpec
        assertThat(spec.intervalDuration).isEqualTo(Duration.ofHours(6).toMillis())
        assertThat(spec.constraints.requiresBatteryNotLow()).isTrue()
        assertThat(spec.constraints.requiresDeviceIdle()).isFalse()
    }

    @Test
    fun `Health Connect is read in the background every six hours, only while the phone is idle`() {
        val spec = FitnessSyncWorker.periodicRequest().workSpec
        assertThat(spec.intervalDuration).isEqualTo(Duration.ofHours(6).toMillis())
        assertThat(spec.constraints.requiresDeviceIdle()).isTrue()
        assertThat(spec.constraints.requiresBatteryNotLow()).isTrue()
    }
}
