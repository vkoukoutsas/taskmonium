package com.vkoukoutsas.taskmonium.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/** UX-04: status colors are used as small text, so they need WCAG AA contrast (4.5:1) on every surface tone. */
class StatusColorsTest {

    // Material 3 baseline: surface, surfaceContainer, surfaceContainerHighest.
    private val lightSurfaces = listOf(Color(0xFFFEF7FF), Color(0xFFF3EDF7), Color(0xFFE6E0E9), Color.White)
    private val darkSurfaces = listOf(Color(0xFF141218), Color(0xFF211F26), Color(0xFF36343B))

    @Test
    fun lightStatusColorsReadOnLightSurfaces() = assertReadable(LightStatusColors, lightSurfaces)

    @Test
    fun darkStatusColorsReadOnDarkSurfaces() = assertReadable(DarkStatusColors, darkSurfaces)

    private fun assertReadable(colors: StatusColors, surfaces: List<Color>) {
        val named = mapOf("onTrack" to colors.onTrack, "warning" to colors.warning, "exceeded" to colors.exceeded)
        for ((name, color) in named) {
            for (surface in surfaces) {
                assertWithMessage("$name on $surface").that(contrast(color, surface)).isAtLeast(AA_TEXT)
            }
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private companion object {
        const val AA_TEXT = 4.5f
    }
}
