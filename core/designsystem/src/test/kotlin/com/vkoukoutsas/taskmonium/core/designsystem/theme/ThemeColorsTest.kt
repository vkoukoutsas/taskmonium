package com.vkoukoutsas.taskmonium.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** REV-22: non-dynamic light/dark palettes define full teal/amber tonal slots with no M3 purple fallback. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThemeColorsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `non-dynamic light and dark schemes contain no M3 purple fallback colors`() {
        val m3PurpleBaseline = setOf(
            Color(0xFF6750A4),
            Color(0xFFEADDFF),
            Color(0xFF21005D),
            Color(0xFF625B71),
            Color(0xFFE8DEF8),
            Color(0xFF1D192B),
            Color(0xFF7D5260),
            Color(0xFFFFD8E4),
            Color(0xFF31111D),
            Color(0xFFD0BCFF),
            Color(0xFF381E72),
            Color(0xFF4F378B),
            Color(0xFFCCC2DC),
            Color(0xFF332D41),
            Color(0xFF4A4458),
            Color(0xFFEFB8C8),
            Color(0xFF492532),
            Color(0xFF633B48),
            Color(0xFFFEF7FF),
            Color(0xFFF3EDF7),
            Color(0xFF141218),
            Color(0xFF211F26),
        )

        listOf("LightColors" to LightColors, "DarkColors" to DarkColors).forEach { (name, scheme) ->
            scheme.allSlots().forEach { (slot, color) ->
                assertWithMessage("$name.$slot must not use M3 purple fallback")
                    .that(color)
                    .isNotIn(m3PurpleBaseline)
            }
        }

        assertThat(LightColors.primary).isEqualTo(Teal40)
        assertThat(LightColors.secondary).isEqualTo(Amber40)
        assertThat(DarkColors.primary).isEqualTo(Teal80)
        assertThat(DarkColors.secondary).isEqualTo(Amber80)
    }

    @Test
    fun `non-dynamic foreground and container pairs meet WCAG AA contrast`() {
        listOf("LightColors" to LightColors, "DarkColors" to DarkColors).forEach { (name, scheme) ->
            val pairs = listOf(
                Triple("onPrimary/primary", scheme.onPrimary, scheme.primary),
                Triple("onPrimaryContainer/primaryContainer", scheme.onPrimaryContainer, scheme.primaryContainer),
                Triple("onSecondary/secondary", scheme.onSecondary, scheme.secondary),
                Triple(
                    "onSecondaryContainer/secondaryContainer",
                    scheme.onSecondaryContainer,
                    scheme.secondaryContainer,
                ),
                Triple("onTertiary/tertiary", scheme.onTertiary, scheme.tertiary),
                Triple("onTertiaryContainer/tertiaryContainer", scheme.onTertiaryContainer, scheme.tertiaryContainer),
                Triple("onSurface/surface", scheme.onSurface, scheme.surface),
                Triple("onSurfaceVariant/surfaceContainer", scheme.onSurfaceVariant, scheme.surfaceContainer),
            )
            pairs.forEach { (label, fg, bg) ->
                assertWithMessage("$name $label contrast")
                    .that(contrast(fg, bg))
                    .isAtLeast(AA_TEXT)
            }
        }
    }

    @Test
    fun `TaskmoniumTheme applies non-dynamic light and dark schemes`() {
        var lightScheme: ColorScheme? = null
        var darkScheme: ColorScheme? = null
        composeRule.setContent {
            TaskmoniumTheme(darkTheme = false, dynamicColor = false) {
                lightScheme = MaterialTheme.colorScheme
            }
            TaskmoniumTheme(darkTheme = true, dynamicColor = false) {
                darkScheme = MaterialTheme.colorScheme
            }
        }
        composeRule.waitForIdle()
        assertThat(lightScheme).isEqualTo(LightColors)
        assertThat(darkScheme).isEqualTo(DarkColors)
    }

    private fun ColorScheme.allSlots(): List<Pair<String, Color>> = listOf(
        "primary" to primary,
        "onPrimary" to onPrimary,
        "primaryContainer" to primaryContainer,
        "onPrimaryContainer" to onPrimaryContainer,
        "inversePrimary" to inversePrimary,
        "secondary" to secondary,
        "onSecondary" to onSecondary,
        "secondaryContainer" to secondaryContainer,
        "onSecondaryContainer" to onSecondaryContainer,
        "tertiary" to tertiary,
        "onTertiary" to onTertiary,
        "tertiaryContainer" to tertiaryContainer,
        "onTertiaryContainer" to onTertiaryContainer,
        "background" to background,
        "onBackground" to onBackground,
        "surface" to surface,
        "onSurface" to onSurface,
        "surfaceVariant" to surfaceVariant,
        "onSurfaceVariant" to onSurfaceVariant,
        "surfaceTint" to surfaceTint,
        "inverseSurface" to inverseSurface,
        "inverseOnSurface" to inverseOnSurface,
        "outline" to outline,
        "outlineVariant" to outlineVariant,
        "surfaceContainerLowest" to surfaceContainerLowest,
        "surfaceContainerLow" to surfaceContainerLow,
        "surfaceContainer" to surfaceContainer,
        "surfaceContainerHigh" to surfaceContainerHigh,
        "surfaceContainerHighest" to surfaceContainerHighest,
    )

    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }

    private companion object {
        const val AA_TEXT = 4.5f
    }
}
