package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
import com.vkoukoutsas.taskmonium.core.common.notifications.NotificationChannelIds
import com.vkoukoutsas.taskmonium.core.model.FitnessImportState
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.UserPreferences
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** UX-19 A: the one-line state each Settings row shows, and the notification kinds on its page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsSummariesTest {
    private val res: Resources get() = RuntimeEnvironment.getApplication().resources

    private fun state(hidden: Int = 0, preferences: UserPreferences = UserPreferences()) = SettingsUiState.Success(
        preferences,
        hasUsageAccess = true,
        lastRefreshedAt = null,
        appVersion = "1.0",
        hiddenAppCount = hidden,
    )

    private fun fitness(
        enabled: Boolean = true,
        permissions: HealthPermissionState = HealthPermissionState.NONE,
        disconnectedAt: Long? = null,
    ) = FitnessSyncStatus(
        availability = HealthAvailability.AVAILABLE,
        permissions = permissions,
        enabled = enabled,
        lastSyncAt = null,
        lastSyncFailed = false,
        import = FitnessImportState(running = false, done = false, importedBackTo = null, floor = null),
        disconnectedAt = disconnectedAt,
    )

    @Test
    fun `tracking names hidden apps and how weeks are cut`() {
        assertEquals("No hidden apps · weeks start Monday", trackingSummary(res, state()))
        assertEquals("1 hidden app · weeks start Monday", trackingSummary(res, state(hidden = 1)))
        assertEquals(
            "3 hidden apps · weeks follow your region",
            trackingSummary(res, state(hidden = 3, preferences = UserPreferences(weekStart = WeekStart.LOCALE))),
        )
    }

    @Test
    fun `fitness shows off, connected, disconnected or not connected`() {
        assertEquals("Off", fitnessSummary(res, fitness(enabled = false)))
        val all = HealthPermissionState(steps = true, exercise = true, history = true, background = true)
        assertEquals("Connected", fitnessSummary(res, fitness(permissions = all)))
        assertEquals("Disconnected; imported data is kept", fitnessSummary(res, fitness(disconnectedAt = 1L)))
        assertEquals("Not connected", fitnessSummary(res, fitness()))
    }

    @Test
    fun `appearance names the theme and wallpaper colors`() {
        assertEquals("Theme follows the system · wallpaper colors", appearanceSummary(res, UserPreferences()))
        assertEquals(
            "Dark theme",
            appearanceSummary(res, UserPreferences(themeMode = ThemeMode.DARK, useDynamicColor = false)),
        )
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek summaries use plurals`() {
        assertEquals("1 κρυφή εφαρμογή · οι εβδομάδες ξεκινούν Δευτέρα", trackingSummary(res, state(hidden = 1)))
        assertEquals(
            "Σκούρο θέμα",
            appearanceSummary(res, UserPreferences(themeMode = ThemeMode.DARK, useDynamicColor = false)),
        )
    }

    @Test
    fun `notification kinds list fitness only while fitness is shown`() {
        val ids = listOf(NotificationChannelIds.LIMITS, NotificationChannelIds.GOALS, NotificationChannelIds.PERSONAL)
        val achievements = NotificationChannelIds.ACHIEVEMENTS
        assertEquals(ids + achievements, notificationChannelRows(fitnessShown = false).map { it.id })
        assertEquals(
            ids + NotificationChannelIds.FITNESS + achievements,
            notificationChannelRows(fitnessShown = true).map { it.id },
        )
    }
}
