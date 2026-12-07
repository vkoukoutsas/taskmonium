package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.vkoukoutsas.taskmonium.core.datastore.di.UserPrefs
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.UsageRetention
import com.vkoukoutsas.taskmonium.core.model.UserPreferences
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject

/**
 * Reads/writes user preferences. Enums are stored by NAME; an unknown/renamed value falls back to the default.
 */
@Suppress("TooManyFunctions") // one getter/setter pair per preference
class UserPreferencesDataSource @Inject constructor(@UserPrefs private val dataStore: DataStore<Preferences>) {
    private val defaults = UserPreferences()

    val userPreferences: Flow<UserPreferences> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            UserPreferences(
                themeMode = p[Keys.THEME_MODE].toEnumOr(defaults.themeMode),
                useDynamicColor = p[Keys.DYNAMIC_COLOR] ?: defaults.useDynamicColor,
                hasCompletedOnboarding = p[Keys.ONBOARDING_DONE] ?: defaults.hasCompletedOnboarding,
                weekStart = p[Keys.WEEK_START].toEnumOr(defaults.weekStart),
                defaultPeriodKind = p[Keys.DEFAULT_PERIOD].toEnumOr(defaults.defaultPeriodKind),
                fitnessEnabled = p[Keys.FITNESS_ENABLED] ?: defaults.fitnessEnabled,
                celebrateFitnessGoals = p[Keys.CELEBRATE_FITNESS] ?: defaults.celebrateFitnessGoals,
                usageRetention = p[Keys.USAGE_RETENTION].toEnumOr(defaults.usageRetention),
                deviceFilter = DeviceFilter.decode(p[Keys.DEVICE_FILTER]),
            )
        }

    /**
     * CAT-02: default categories were created once. Stays set after the user deletes them all, so deleting never
     * brings the defaults back.
     */
    val categoriesSeeded: Flow<Boolean> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[Keys.CATEGORIES_SEEDED] ?: false }

    suspend fun setCategoriesSeeded() = set { it[Keys.CATEGORIES_SEEDED] = true }

    /**
     * GOAL-15: the user's order of goals and limits as rule uids, first = top. Kept here instead of a Room column, so
     * no migration is needed; uids survive export and import. Empty until the user reorders.
     */
    val ruleOrder: Flow<List<String>> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p -> p[Keys.RULE_ORDER]?.split(ORDER_SEPARATOR)?.filter { it.isNotBlank() }.orEmpty() }

    suspend fun setRuleOrder(uids: List<String>) = set { it[Keys.RULE_ORDER] = uids.joinToString(ORDER_SEPARATOR) }

    /**
     * UX-22: the app asked for the notification permission at least once. Survives restarts, so a later "Allow"
     * after a permanent denial opens the notification settings instead of a prompt Android no longer shows.
     */
    val notificationPermissionAsked: Flow<Boolean> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[Keys.NOTIFICATIONS_ASKED] ?: false }

    suspend fun setNotificationPermissionAsked() = set { it[Keys.NOTIFICATIONS_ASKED] = true }

    suspend fun setThemeMode(mode: ThemeMode) = set { it[Keys.THEME_MODE] = mode.name }
    suspend fun setDynamicColor(enabled: Boolean) = set { it[Keys.DYNAMIC_COLOR] = enabled }
    suspend fun setOnboardingCompleted() = set { it[Keys.ONBOARDING_DONE] = true }
    suspend fun setWeekStart(weekStart: WeekStart) = set { it[Keys.WEEK_START] = weekStart.name }
    suspend fun setDefaultPeriodKind(kind: PeriodKind) = set { it[Keys.DEFAULT_PERIOD] = kind.name }
    suspend fun setFitnessEnabled(enabled: Boolean) = set { it[Keys.FITNESS_ENABLED] = enabled }
    suspend fun setCelebrateFitnessGoals(enabled: Boolean) = set { it[Keys.CELEBRATE_FITNESS] = enabled }
    suspend fun setUsageRetention(retention: UsageRetention) = set { it[Keys.USAGE_RETENTION] = retention.name }
    suspend fun setDeviceFilter(filter: DeviceFilter) = set { it[Keys.DEVICE_FILTER] = filter.encode() }

    private suspend fun set(block: (MutablePreferences) -> Unit) {
        dataStore.edit { block(it) }
    }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val WEEK_START = stringPreferencesKey("week_start")
        val DEFAULT_PERIOD = stringPreferencesKey("default_period_kind")
        val CATEGORIES_SEEDED = booleanPreferencesKey("categories_seeded")
        val FITNESS_ENABLED = booleanPreferencesKey("fitness_enabled")
        val CELEBRATE_FITNESS = booleanPreferencesKey("celebrate_fitness_goals")
        val RULE_ORDER = stringPreferencesKey("rule_order")
        val NOTIFICATIONS_ASKED = booleanPreferencesKey("notification_permission_asked")
        val USAGE_RETENTION = stringPreferencesKey("usage_retention")
        val DEVICE_FILTER = stringPreferencesKey("device_filter")
    }
}

/** Uids are UUIDs, so they never contain a comma. */
private const val ORDER_SEPARATOR = ","

private inline fun <reified T : Enum<T>> String?.toEnumOr(default: T): T =
    this?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: default
