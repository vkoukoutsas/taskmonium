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
    /** DATA-02: how long screen-time history is kept on this phone. */
    val usageRetention: UsageRetention = UsageRetention.FOREVER,
    /** DATA-10: whose screen time Today and App detail show. */
    val deviceFilter: DeviceFilter = DeviceFilter.ThisPhone,
)

/** DATA-02: [days] of screen-time history to keep, counting today; null keeps everything. */
@Suppress("MagicNumber") // the day counts are the options
enum class UsageRetention(val days: Int?, val label: String) {
    FOREVER(null, "Forever"),
    ONE_YEAR(365, "1 year"),
    DAYS_90(90, "90 days"),
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }
