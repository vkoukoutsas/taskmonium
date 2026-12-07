package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.LastSeenProgress
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.UsageRetention
import com.vkoukoutsas.taskmonium.core.model.UserPreferences
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

class TestUserDataRepository(initial: UserPreferences = UserPreferences()) : UserDataRepository {
    private val prefs = MutableStateFlow(initial)
    override val userPreferences: StateFlow<UserPreferences> = prefs

    override suspend fun setThemeMode(mode: ThemeMode) = prefs.update { it.copy(themeMode = mode) }
    override suspend fun setDynamicColor(enabled: Boolean) = prefs.update { it.copy(useDynamicColor = enabled) }
    override suspend fun setOnboardingCompleted() = prefs.update { it.copy(hasCompletedOnboarding = true) }
    override suspend fun setWeekStart(weekStart: WeekStart) = prefs.update { it.copy(weekStart = weekStart) }
    override suspend fun setDefaultPeriodKind(kind: PeriodKind) = prefs.update { it.copy(defaultPeriodKind = kind) }
    override suspend fun setFitnessEnabled(enabled: Boolean) = prefs.update { it.copy(fitnessEnabled = enabled) }
    override suspend fun setCelebrateFitnessGoals(enabled: Boolean) =
        prefs.update { it.copy(celebrateFitnessGoals = enabled) }

    override suspend fun setUsageRetention(retention: UsageRetention) =
        prefs.update { it.copy(usageRetention = retention) }

    override suspend fun setDeviceFilter(filter: DeviceFilter) = prefs.update { it.copy(deviceFilter = filter) }

    private val asked = MutableStateFlow(false)
    override val notificationPermissionAsked: StateFlow<Boolean> = asked
    override suspend fun setNotificationPermissionAsked() {
        asked.value = true
    }

    /** GOAL-17. */
    override val lastSeenHero = MutableStateFlow<LastSeenProgress?>(null)
    override suspend fun setLastSeenHero(seen: LastSeenProgress) {
        lastSeenHero.value = seen
    }
}
