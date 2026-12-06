package com.vkoukoutsas.taskmonium

import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** HCD-12 / H6: the rationale lists exactly what the build declares, grouped. */
class HealthRationaleTextTest {
    @Test
    fun `release names only steps and exercise, and no cycle or route text`() {
        val text = rationaleText(HealthPermissionState.DEFAULT_OFFERED, routes = false)
        assertEquals(listOf("• Activity: Steps, exercise"), text.filter { it.startsWith("•") })
        assertFalse(text.any { "Cycle" in it || "route" in it })
    }

    @Test
    fun `the full build lists every group and says where cycle data and routes go`() {
        val text = rationaleText(HealthDataType.entries.toSet(), routes = true)
        val groups = text.filter { it.startsWith("•") }.map { it.substringAfter("• ").substringBefore(":") }
        assertEquals(
            listOf("Activity", "Body measurements", "Vitals", "Sleep", "Nutrition", "Cycle tracking", "Mindfulness"),
            groups,
        )
        assertTrue(text.any { "never part of Android backup" in it })
        assertTrue(text.any { "route" in it && "Android backup" in it })
        assertTrue(text.any { "VO2 max" in it })
    }
}
