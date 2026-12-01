package com.vkoukoutsas.taskmonium.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Brand palette (DES-01): calm teal (focus) + warm amber (attention / limits).
// Used when dynamic color is off. Generate a full scheme with Material Theme Builder when refining.
internal val Teal40 = Color(0xFF00696B)
internal val Teal80 = Color(0xFF4CDADB)
internal val Amber40 = Color(0xFF7B5800)
internal val Amber80 = Color(0xFFF8BD2A)

/** One set of goal/limit state colors (UX-04). Each is used as text and icon color, so each needs ≥ 4.5:1. */
@Immutable
data class StatusColors(val onTrack: Color, val warning: Color, val exceeded: Color)

/** For light surfaces: dark tones (Material error tone 40 for exceeded). */
val LightStatusColors = StatusColors(
    onTrack = Color(0xFF1B5E20),
    warning = Color(0xFF7A5200),
    exceeded = Color(0xFFB3261E),
)

/** For dark surfaces: light tones (Material error tone 80 for exceeded). */
val DarkStatusColors = StatusColors(
    onTrack = Color(0xFF81C784),
    warning = Color(0xFFFFCF5C),
    exceeded = Color(0xFFFFB4AB),
)

internal val LocalStatusColors = staticCompositionLocalOf { LightStatusColors }

/**
 * Semantic colors for goal/limit states (GOAL epic), independent of the wallpaper palette. They follow the light or
 * dark theme chosen in [TaskmoniumTheme] (UX-04).
 */
object UsageColors {
    val OnTrack: Color
        @Composable @ReadOnlyComposable
        get() = LocalStatusColors.current.onTrack

    val Warning: Color
        @Composable @ReadOnlyComposable
        get() = LocalStatusColors.current.warning

    val Exceeded: Color
        @Composable @ReadOnlyComposable
        get() = LocalStatusColors.current.exceeded
}
