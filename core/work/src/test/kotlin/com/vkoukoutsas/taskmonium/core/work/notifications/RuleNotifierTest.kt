package com.vkoukoutsas.taskmonium.core.work.notifications

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.domain.RuleNotification
import com.vkoukoutsas.taskmonium.core.domain.RuleNotificationKind
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** ARCH-12: the notifier posts only with permission, picks the channel per area and adds the CUS-09 log action. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RuleNotifierTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val notifier = RuleNotifier(app)
    private val manager = app.getSystemService(NotificationManager::class.java)

    @Test
    fun `nothing is posted without the notification permission`() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertThat(notifier.canPost()).isFalse()
        assertThat(notifier.post(listOf(limit(1)))).isEmpty()
        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }

    @Test
    @Config(sdk = [33])
    fun `on Android 13 the runtime permission is checked`() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertThat(notifier.canPost()).isFalse()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertThat(notifier.canPost()).isTrue()
    }

    @Test
    @Config(sdk = [31])
    fun `on Android 12 notifications post without the runtime permission`() = assertPostsWithoutRuntimePermission()

    @Test
    @Config(sdk = [32])
    fun `on Android 12L notifications post without the runtime permission`() = assertPostsWithoutRuntimePermission()

    @Test
    @Config(sdk = [31])
    fun `on Android 12 the app notification switch still applies`() {
        shadowOf(manager).setNotificationsEnabled(false)
        assertThat(notifier.canPost()).isFalse()
        assertThat(notifier.post(listOf(limit(11)))).isEmpty()
    }

    /** REV-02: before Android 13 the permission is install-time; a denied runtime check must not matter. */
    private fun assertPostsWithoutRuntimePermission() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertThat(notifier.canPost()).isTrue()
        val sent = listOf(limit(10))
        assertThat(notifier.post(sent)).isEqualTo(sent)
        assertThat(shadowOf(manager).allNotifications).hasSize(1)
    }

    @Test
    fun `each area posts on its own channel`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val sent = listOf(
            limit(1),
            reminder(2, TrackingDomain.SCREEN_TIME),
            reminder(3, TrackingDomain.FITNESS),
            reminder(4, TrackingDomain.CUSTOM),
        )

        assertThat(notifier.post(sent)).isEqualTo(sent)

        val channels = sent.associate { it.ruleId to shadowOf(manager).getNotification(it.notificationId).channelId }
        assertThat(channels).containsExactly(
            1L,
            RuleNotifier.CHANNEL_LIMITS,
            2L,
            RuleNotifier.CHANNEL_GOALS,
            3L,
            RuleNotifier.CHANNEL_FITNESS,
            4L,
            RuleNotifier.CHANNEL_PERSONAL,
        )
        assertThat(manager.notificationChannels.map { it.id }).containsAtLeast(
            RuleNotifier.CHANNEL_LIMITS,
            RuleNotifier.CHANNEL_GOALS,
            RuleNotifier.CHANNEL_FITNESS,
            RuleNotifier.CHANNEL_PERSONAL,
        )
    }

    @Test
    fun `a personal reminder carries the log action, a limit does not`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val personal = reminder(5, TrackingDomain.CUSTOM).copy(quickAction = "+1 glass")
        notifier.post(listOf(personal, limit(6)))

        val withAction = shadowOf(manager).getNotification(personal.notificationId)
        assertThat(withAction.actions.map { it.title.toString() }).containsExactly("+1 glass")
        assertThat(withAction.category).isEqualTo(NotificationCompat.CATEGORY_REMINDER)
        assertThat(shadowOf(manager).getNotification(limit(6).notificationId).actions).isNull()
    }

    @Test
    fun `a personal reminder hides its text on the lock screen, a limit does not`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val personal = reminder(8, TrackingDomain.CUSTOM)
        notifier.post(listOf(personal, limit(9)))

        val hidden = shadowOf(manager).getNotification(personal.notificationId)
        assertThat(hidden.visibility).isEqualTo(NotificationCompat.VISIBILITY_PRIVATE)
        assertThat(hidden.publicVersion.channelId).isEqualTo(RuleNotifier.CHANNEL_PERSONAL)
        assertThat(hidden.publicVersion.extras.getString(NotificationCompat.EXTRA_TITLE))
            .isEqualTo("Personal reminder")
        assertThat(shadowOf(manager).getNotification(limit(9).notificationId).publicVersion).isNull()
    }

    @Test
    fun `a combined reminder hides its text on the lock screen using the goals channel`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val combined = reminder(12, TrackingDomain.COMBINED)
        notifier.post(listOf(combined))

        val posted = shadowOf(manager).getNotification(combined.notificationId)
        assertThat(posted.channelId).isEqualTo(RuleNotifier.CHANNEL_GOALS)
        assertThat(posted.visibility).isEqualTo(NotificationCompat.VISIBILITY_PRIVATE)
        assertThat(posted.publicVersion.channelId).isEqualTo(RuleNotifier.CHANNEL_GOALS)
        assertThat(posted.publicVersion.extras.getString(NotificationCompat.EXTRA_TITLE))
            .isEqualTo("Personal reminder")
    }

    @Test
    fun `GOAL-08 a screen-time or combined goal reached goes to the goals channel, not limits`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val screenTime = reminder(14, TrackingDomain.SCREEN_TIME).copy(kind = RuleNotificationKind.GOAL_REACHED)
        val combined = reminder(15, TrackingDomain.COMBINED).copy(kind = RuleNotificationKind.GOAL_REACHED)
        notifier.post(listOf(screenTime, combined))

        assertThat(shadowOf(manager).getNotification(screenTime.notificationId).channelId)
            .isEqualTo(RuleNotifier.CHANNEL_GOALS)
        assertThat(shadowOf(manager).getNotification(combined.notificationId).channelId)
            .isEqualTo(RuleNotifier.CHANNEL_GOALS)
    }

    @Test
    @Config(qualifiers = "el")
    fun `channels and the lock-screen title follow the app language`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notifier.ensureChannels()
        val names = manager.notificationChannels.associate { it.id to it.name.toString() }
        assertThat(names[RuleNotifier.CHANNEL_LIMITS]).isEqualTo("Όρια")
        assertThat(names[RuleNotifier.CHANNEL_ACHIEVEMENTS]).isEqualTo("Επιτεύγματα")
        val personal = reminder(13, TrackingDomain.CUSTOM)
        notifier.post(listOf(personal))
        assertThat(
            shadowOf(manager).getNotification(personal.notificationId).publicVersion.extras
                .getString(NotificationCompat.EXTRA_TITLE),
        ).isEqualTo("Προσωπική υπενθύμιση")
    }

    @Test
    fun `cancel removes a posted notification`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val sent = limit(7)
        notifier.post(listOf(sent))
        notifier.cancel(sent.notificationId)
        assertThat(shadowOf(manager).allNotifications).isEmpty()
    }

    private fun limit(ruleId: Long) = RuleNotification(
        ruleId = ruleId,
        kind = RuleNotificationKind.LIMIT_REACHED,
        title = "Limit reached",
        text = "Chat: 30 min today",
        keys = listOf("$ruleId|limit"),
    )

    private fun reminder(ruleId: Long, domain: TrackingDomain) = RuleNotification(
        ruleId = ruleId,
        kind = RuleNotificationKind.GOAL_REMINDER,
        title = "Reminder",
        text = "Not done yet",
        keys = listOf("$ruleId|remind"),
        domain = domain,
    )
}
