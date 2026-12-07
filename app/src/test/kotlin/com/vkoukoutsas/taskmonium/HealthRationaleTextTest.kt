package com.vkoukoutsas.taskmonium

import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** HCD-12 / H6: the rationale lists exactly what the build declares, grouped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class HealthRationaleTextTest {
    private val res get() = RuntimeEnvironment.getApplication().resources

    @Test
    fun `release names only steps and exercise, and no cycle or route text`() {
        val text = rationaleText(res, HealthPermissionState.DEFAULT_OFFERED, routes = false)
        assertEquals(listOf("• Activity: Steps, exercise"), text.filter { it.startsWith("•") })
        assertFalse(text.any { "Cycle" in it || "route" in it })
    }

    @Test
    fun `the full build lists every group and says where cycle data and routes go`() {
        val text = rationaleText(res, HealthDataType.entries.toSet(), routes = true)
        val groups = text.filter { it.startsWith("•") }.map { it.substringAfter("• ").substringBefore(":") }
        assertEquals(
            listOf("Activity", "Body measurements", "Vitals", "Sleep", "Nutrition", "Cycle tracking", "Mindfulness"),
            groups,
        )
        assertTrue(text.any { "never part of Android backup" in it })
        assertTrue(text.any { "route" in it && "Android backup" in it })
        assertTrue(text.any { "VO2 max" in it })
    }

    @Test
    @Config(qualifiers = "el")
    fun `the rationale is in Greek`() {
        val text = rationaleText(res, HealthPermissionState.DEFAULT_OFFERED, routes = false)
        assertEquals(listOf("• Δραστηριότητα: Βήματα, άσκηση"), text.filter { it.startsWith("•") })
        assertTrue(text.first().startsWith("Το Taskmonium διαβάζει"))
    }
}
