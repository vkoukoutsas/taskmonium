package com.vkoukoutsas.taskmonium.core.model

/** Per-device preferences, stored in DataStore. */
data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = true,
    /** Set once the user has seen the onboarding explanation (usage access itself is checked live). */
    val hasCompletedOnboarding: Boolean = false,
    /** How weeks are cut and numbered (RANGE-09). */
    val weekStart: WeekStart = WeekStart.ISO,
    /** Range the usage screen opens with: the last one the user picked (RANGE-04). */
    val defaultPeriodKind: PeriodKind = PeriodKind.DAY,
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }
