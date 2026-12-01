package com.vkoukoutsas.taskmonium.core.model

import java.time.LocalDate

/**
 * One continuous stretch of an app being in the foreground (on screen, screen on, unlocked).
 * Sessions never cross local midnight: the ingester splits them, so every session belongs to exactly one [day].
 */
data class UsageSession(val packageName: String, val startMillis: Long, val endMillis: Long, val day: LocalDate) {
    val durationMillis: Long get() = endMillis - startMillis
}

/** Usage of one app on one day. */
data class AppUsage(
    val app: TrackedApp,
    val foregroundMillis: Long,
    /** Number of separate sessions ("opens") that day. */
    val sessionCount: Int,
    val lastUsedAtMillis: Long,
)

/** Everything the "Today" screen needs for one day. Apps are sorted by most used first. */
data class DailyUsage(val date: LocalDate, val apps: List<AppUsage>) {
    val totalForegroundMillis: Long get() = apps.sumOf { it.foregroundMillis }
    val totalSessions: Int get() = apps.sumOf { it.sessionCount }
}

/** Clipped total of a [TimeRange]: sessions crossing its edges count only their part inside. */
data class RangeTotal(val foregroundMillis: Long, val sessionCount: Int, val longestSessionMillis: Long) {
    companion object {
        val Empty = RangeTotal(0, 0, 0)
    }
}
