package com.vkoukoutsas.taskmonium.feature.goals

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** REV-02: no runtime permission or prompt on Android 12/12L (minSdk 31); the runtime flow from Android 13. */
@RunWith(RobolectricTestRunner::class)
class NotificationPermissionTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val manager = app.getSystemService(NotificationManager::class.java)

    @Test
    @Config(sdk = [31])
    fun `Android 12 treats the permission as granted and never prompts`() = assertGrantedWithoutPrompt()

    @Test
    @Config(sdk = [32])
    fun `Android 12L treats the permission as granted and never prompts`() = assertGrantedWithoutPrompt()

    @Test
    @Config(sdk = [32])
    fun `Android 12L with notifications off in Settings sends the user to Settings`() {
        shadowOf(manager).setNotificationsEnabled(false)
        assertThat(app.notificationsAllowed()).isFalse()
        assertThat(app.notificationRequest(askedBefore = false, allowed = false))
            .isEqualTo(NotificationRequest.APP_SETTINGS)
    }

    @Test
    @Config(sdk = [33])
    fun `Android 13 checks the runtime permission and prompts when never asked`() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertThat(app.hasPostPermission()).isFalse()
        assertThat(app.notificationsAllowed()).isFalse()
        assertThat(app.notificationRequest(askedBefore = false, allowed = false))
            .isEqualTo(NotificationRequest.RUNTIME_PROMPT)

        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertThat(app.hasPostPermission()).isTrue()
        assertThat(app.notificationsAllowed()).isTrue()
    }

    @Test
    @Config(sdk = [36])
    fun `Android 16 sends the user to Settings once the prompt is no longer shown`() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // Asked before and no activity to show a rationale: Android would not show the prompt again.
        assertThat(app.notificationRequest(askedBefore = true, allowed = false))
            .isEqualTo(NotificationRequest.APP_SETTINGS)
    }

    @Test
    @Config(sdk = [33])
    fun `Android 13 granted but blocked in Settings sends the user to Settings`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(false)
        assertThat(app.notificationsAllowed()).isFalse()
        assertThat(app.notificationRequest(askedBefore = false, allowed = false))
            .isEqualTo(NotificationRequest.APP_SETTINGS)
    }

    private fun assertGrantedWithoutPrompt() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertThat(app.hasPostPermission()).isTrue()
        assertThat(app.notificationsAllowed()).isTrue()
        assertThat(app.notificationRequest(askedBefore = false, allowed = true))
            .isEqualTo(NotificationRequest.APP_SETTINGS)
        assertThat(app.notificationRequest(askedBefore = false, allowed = false))
            .isEqualTo(NotificationRequest.APP_SETTINGS)
    }
}
