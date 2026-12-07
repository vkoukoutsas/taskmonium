package com.vkoukoutsas.taskmonium.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** DATA-10: the saved filter round-trips and falls back to this phone when its device is gone. */
class DeviceFilterTest {
    @Test
    fun `encode and decode round-trip`() {
        listOf(DeviceFilter.ThisPhone, DeviceFilter.AllDevices, DeviceFilter.Device("a:b")).forEach {
            assertThat(DeviceFilter.decode(it.encode())).isEqualTo(it)
        }
        assertThat(DeviceFilter.decode(null)).isEqualTo(DeviceFilter.ThisPhone)
        assertThat(DeviceFilter.decode("device:")).isEqualTo(DeviceFilter.ThisPhone)
        assertThat(DeviceFilter.decode("nonsense")).isEqualTo(DeviceFilter.ThisPhone)
    }

    @Test
    fun `a filter needs an imported phone`() {
        val tablet = DeviceInfo("tablet", "Tablet")
        assertThat(DeviceFilter.effective(DeviceFilter.AllDevices, emptyList())).isEqualTo(DeviceFilter.ThisPhone)
        assertThat(DeviceFilter.effective(DeviceFilter.AllDevices, listOf(tablet))).isEqualTo(DeviceFilter.AllDevices)
        assertThat(DeviceFilter.effective(DeviceFilter.Device("old"), listOf(tablet))).isEqualTo(DeviceFilter.ThisPhone)
        assertThat(DeviceFilter.effective(DeviceFilter.Device("tablet"), listOf(tablet)))
            .isEqualTo(DeviceFilter.Device("tablet"))
    }

    @Test
    fun `only this phone's extras belong to this phone and all devices`() {
        assertThat(DeviceFilter.ThisPhone.includesThisPhone).isTrue()
        assertThat(DeviceFilter.AllDevices.includesThisPhone).isTrue()
        assertThat(DeviceFilter.Device("x").includesThisPhone).isFalse()
    }
}
