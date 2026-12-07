package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.datastore.GoalSeenDataSource
import com.vkoukoutsas.taskmonium.core.datastore.UserPreferencesDataSource
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.LastSeenProgress
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.UsageRetention
import com.vkoukoutsas.taskmonium.core.model.UserPreferences
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

interface UserDataRepository {
    val userPreferences: Flow<UserPreferences>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setDynamicColor(enabled: Boolean)
    suspend fun setOnboardingCompleted()
    suspend fun setWeekStart(weekStart: WeekStart)
    suspend fun setDefaultPeriodKind(kind: PeriodKind)
    suspend fun setFitnessEnabled(enabled: Boolean)
    suspend fun setCelebrateFitnessGoals(enabled: Boolean)
    suspend fun setUsageRetention(retention: UsageRetention)
    suspend fun setDeviceFilter(filter: DeviceFilter)

    /** UX-22: the notification permission was requested at least once (survives restarts). */
    val notificationPermissionAsked: Flow<Boolean>
    suspend fun setNotificationPermissionAsked()

    /** GOAL-17: the hero ring's value when the Goals tab was last left. */
    val lastSeenHero: Flow<LastSeenProgress?>
    suspend fun setLastSeenHero(seen: LastSeenProgress)
}

internal class DefaultUserDataRepository @Inject constructor(
    private val dataSource: UserPreferencesDataSource,
    private val goalSeen: GoalSeenDataSource,
) : UserDataRepository {
    override val userPreferences: Flow<UserPreferences> = dataSource.userPreferences
    override suspend fun setThemeMode(mode: ThemeMode) = dataSource.setThemeMode(mode)
    override suspend fun setDynamicColor(enabled: Boolean) = dataSource.setDynamicColor(enabled)
    override suspend fun setOnboardingCompleted() = dataSource.setOnboardingCompleted()
    override suspend fun setWeekStart(weekStart: WeekStart) = dataSource.setWeekStart(weekStart)
    override suspend fun setDefaultPeriodKind(kind: PeriodKind) = dataSource.setDefaultPeriodKind(kind)
    override suspend fun setFitnessEnabled(enabled: Boolean) = dataSource.setFitnessEnabled(enabled)
    override suspend fun setCelebrateFitnessGoals(enabled: Boolean) = dataSource.setCelebrateFitnessGoals(enabled)
    override suspend fun setUsageRetention(retention: UsageRetention) = dataSource.setUsageRetention(retention)
    override suspend fun setDeviceFilter(filter: DeviceFilter) = dataSource.setDeviceFilter(filter)
    override val notificationPermissionAsked: Flow<Boolean> = dataSource.notificationPermissionAsked
    override suspend fun setNotificationPermissionAsked() = dataSource.setNotificationPermissionAsked()
    override val lastSeenHero: Flow<LastSeenProgress?> = goalSeen.lastSeenHero
    override suspend fun setLastSeenHero(seen: LastSeenProgress) = goalSeen.setLastSeenHero(seen)
}
