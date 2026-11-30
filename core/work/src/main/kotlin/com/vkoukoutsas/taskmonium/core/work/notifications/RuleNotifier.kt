package com.vkoukoutsas.taskmonium.core.work.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.vkoukoutsas.taskmonium.core.domain.RuleNotification
import com.vkoukoutsas.taskmonium.core.domain.RuleNotificationKind
import com.vkoukoutsas.taskmonium.core.work.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Posts GOAL-06 notifications on two channels the user can tune separately in Android settings:
 * "Limits" (80 % and 100 %) and "Goal reminders". A plain phone notification: nothing is blocked (ADR-0009).
 * Tapping it opens the app.
 */
class RuleNotifier @Inject constructor(@ApplicationContext private val context: Context) {

    /** Notifications allowed: the runtime permission (Android 13+) and the app's notification switch. */
    fun canPost(): Boolean = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED && NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun ensureChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_LIMITS, "Limits", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "When an app or category reaches 80 % and 100 % of its limit"
                },
                NotificationChannel(CHANNEL_GOALS, "Goal reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "A daily reminder while a goal isn't reached yet"
                },
            ),
        )
    }

    /** Returns the notifications actually posted (none without permission). */
    fun post(notifications: List<RuleNotification>): List<RuleNotification> {
        if (notifications.isEmpty() || !canPost()) return emptyList()
        ensureChannels()
        val manager = NotificationManagerCompat.from(context)
        return try {
            notifications.forEach { manager.notify(it.notificationId, build(it)) }
            notifications
        } catch (_: SecurityException) {
            emptyList() // permission revoked between the check and posting: try again next time
        }
    }

    private fun build(notification: RuleNotification): Notification {
        val reminder = notification.kind == RuleNotificationKind.GOAL_REMINDER
        return NotificationCompat.Builder(context, if (reminder) CHANNEL_GOALS else CHANNEL_LIMITS)
            .setSmallIcon(R.drawable.ic_notification_goal)
            .setContentTitle(notification.title)
            .setContentText(notification.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notification.text))
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .setCategory(if (reminder) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
            .build()
    }
    private fun openApp(): PendingIntent? = context.packageManager.getLaunchIntentForPackage(context.packageName)
        ?.let {
            PendingIntent.getActivity(
                context,
                0,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

    companion object {
        const val CHANNEL_LIMITS = "limits"
        const val CHANNEL_GOALS = "goal_reminders"
    }
}
