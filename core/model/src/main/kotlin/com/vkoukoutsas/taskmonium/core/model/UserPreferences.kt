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
    /** FIT-10 "Show fitness": the Fitness tab and fitness goals; off = nothing reads Health Connect. */
    val fitnessEnabled: Boolean = true,
    /** FIT-14: a "Goal reached" notification for fitness goals. */
    val celebrateFitnessGoals: Boolean = true,
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }
