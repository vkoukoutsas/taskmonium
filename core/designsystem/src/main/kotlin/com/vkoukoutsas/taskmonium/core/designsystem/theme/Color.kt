package com.vkoukoutsas.taskmonium.core.designsystem.theme

import androidx.compose.ui.graphics.Color

// Brand palette (DES-01): calm teal (focus) + warm amber (attention / limits).
// Used when dynamic color is off. Generate a full scheme with Material Theme Builder when refining.
internal val Teal40 = Color(0xFF00696B)
internal val Teal80 = Color(0xFF4CDADB)
internal val Amber40 = Color(0xFF7B5800)
internal val Amber80 = Color(0xFFF8BD2A)

/** Semantic colors for goal/limit states (GOAL epic), independent of the wallpaper palette. */
object UsageColors {
    val OnTrack = Color(0xFF2E7D32)
    val Warning = Color(0xFFF9A825)
    val Exceeded = Color(0xFFC62828)
}
