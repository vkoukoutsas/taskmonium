package com.vkoukoutsas.taskmonium.core.model

/** Per-device preferences, stored in DataStore. */
data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = true,
    /** Set once the user has seen the onboarding explanation (usage access itself is checked live). */
    val hasCompletedOnboarding: Boolean = false,
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }
