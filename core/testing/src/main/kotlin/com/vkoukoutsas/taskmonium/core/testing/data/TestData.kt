package com.vkoukoutsas.taskmonium.core.testing.data

import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.DailyUsage
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import java.time.LocalDate

/** Builders with sensible defaults so tests only state what matters. */
object TestData {
    val today: LocalDate = LocalDate.of(2026, 11, 30)

    fun app(packageName: String = "com.example.app", label: String = "Example", categoryId: Long? = null) =
        TrackedApp(packageName = packageName, label = label, categoryId = categoryId)

    fun appUsage(
        packageName: String = "com.example.app",
        minutes: Int = 10,
        sessions: Int = 1,
        categoryId: Long? = null,
    ) = AppUsage(app(packageName, packageName.substringAfterLast('.'), categoryId), minutes * MINUTE_MS, sessions, 0)

    private const val MINUTE_MS = 60_000L

    fun dailyUsage(date: LocalDate = today, vararg apps: AppUsage) = DailyUsage(date, apps.toList())
}
