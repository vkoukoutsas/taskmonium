package com.vkoukoutsas.taskmonium.core.healthconnect

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** HCD-12 / H6: what each build declares, and what the permission dialog asks for. */
class HealthPermissionsTest {
    private fun declared(sourceSet: String): Set<String> {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File("src/$sourceSet/AndroidManifest.xml"))
        val nodes = doc.getElementsByTagName("uses-permission")
        return (0 until nodes.length).mapTo(HashSet()) {
            nodes.item(it).attributes.getNamedItemNS(ANDROID_NS, "name").nodeValue
        }
    }

    @Test
    fun `the release manifest declares only the shipped features' types`() {
        val healthData = declared("main").filter { it.startsWith("android.permission.health.READ_") }
        assertThat(healthData).containsExactly(
            HealthPermissionNames.READ_STEPS,
            HealthPermissionNames.READ_EXERCISE,
            HealthPermissionNames.READ_HISTORY,
            HealthPermissionNames.READ_IN_BACKGROUND,
        )
    }

    @Test
    fun `the debug manifest adds every other catalog type and routes, nothing else`() {
        val all = HealthDataType.entries.mapTo(HashSet()) { HealthPermissionNames.of(it) } +
            HealthPermissionNames.READ_EXERCISE_ROUTES
        assertThat(declared("main") + declared("debug")).containsAtLeastElementsIn(all)
        assertThat(declared("debug")).containsExactlyElementsIn(all - declared("main"))
    }

    @Test
    fun `the dialog asks for the offered types once each, routes, history and background`() {
        val state = HealthPermissionState.NONE.copy(
            offered = setOf(HealthDataType.STEPS, HealthDataType.MENSTRUATION_FLOW, HealthDataType.MENSTRUATION_PERIOD),
            routesOffered = true,
        )
        assertThat(HealthPermissionNames.toRequest(state)).containsExactly(
            HealthPermissionNames.READ_STEPS,
            "android.permission.health.READ_MENSTRUATION", // shared by flow and period
            HealthPermissionNames.READ_EXERCISE_ROUTES,
            HealthPermissionNames.READ_HISTORY,
            HealthPermissionNames.READ_IN_BACKGROUND,
        )
        val release = HealthPermissionState.NONE.copy(historyAvailable = false, backgroundAvailable = false)
        assertThat(HealthPermissionNames.toRequest(release))
            .containsExactly(HealthPermissionNames.READ_STEPS, HealthPermissionNames.READ_EXERCISE)
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}
