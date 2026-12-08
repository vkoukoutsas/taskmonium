package com.vkoukoutsas.taskmonium.core.work.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.vkoukoutsas.taskmonium.core.common.notifications.NotificationChannelIds
import com.vkoukoutsas.taskmonium.core.domain.RuleNotification
import com.vkoukoutsas.taskmonium.core.domain.RuleNotificationKind
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.work.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * Posts GOAL-06 / FIT-14 / CUS-08 notifications on four channels the user can tune separately in Android settings:
 * "Limits" (80 % and 100 %), "Goal reminders", "Fitness reminders" and "Personal reminders". A plain phone
 * notification: nothing is blocked (ADR-0009). Tapping it opens the Goals tab on the notification's area; a personal
 * reminder also has a "Done" / "+1" action (CUS-09).
 */
class RuleNotifier @Inject constructor(@ApplicationContext private val context: Context) {

    /** Notifications allowed: the runtime permission (Android 13+) and the app's notification switch. */
    fun canPost(): Boolean = hasPostPermission() && NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** REV-02: POST_NOTIFICATIONS is a runtime permission only from Android 13; on 12/12L it is always granted. */
    private fun hasPostPermission(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    fun ensureChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannels(
            listOf(
                channel(CHANNEL_LIMITS, R.string.channel_limits, R.string.channel_limits_description),
                channel(CHANNEL_GOALS, R.string.channel_goals, R.string.channel_goals_description),
                channel(CHANNEL_FITNESS, R.string.channel_fitness, R.string.channel_fitness_description),
                channel(CHANNEL_PERSONAL, R.string.channel_personal, R.string.channel_personal_description),
                achievementsChannel(context),
            ),
        )
    }

    /** I18N-01: names and descriptions follow the app language; Android updates them on the next creation. */
    private fun channel(id: String, @StringRes name: Int, @StringRes description: Int) =
        NotificationChannel(id, context.getString(name), NotificationManager.IMPORTANCE_DEFAULT).apply {
            this.description = context.getString(description)
        }

    /** CUS-09: replaces a reminder after its action logged it ("Logged. 6 of 8 glasses."), without a button. */
    fun showLogged(notificationId: Int, title: String, text: String) {
        if (!canPost()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_PERSONAL)
            .setSmallIcon(R.drawable.ic_notification_goal)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openGoals(TrackingDomain.CUSTOM))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setTimeoutAfter(LOGGED_TIMEOUT_MS)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .hideOnLockScreen(CHANNEL_PERSONAL)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            cancel(notificationId)
        }
    }

    fun cancel(notificationId: Int) = NotificationManagerCompat.from(context).cancel(notificationId)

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
        val channel = when {
            notification.domain == TrackingDomain.FITNESS -> CHANNEL_FITNESS

            notification.domain == TrackingDomain.CUSTOM -> CHANNEL_PERSONAL

            // GOAL-08: a screen-time or combined "Goal reached" is a goal notice, not a limit alert.
            reminder || notification.kind == RuleNotificationKind.GOAL_REACHED -> CHANNEL_GOALS

            else -> CHANNEL_LIMITS
        }
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification_goal)
            .setContentTitle(notification.title)
            .setContentText(notification.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notification.text))
            .setContentIntent(openGoals(notification.domain))
            .setAutoCancel(true)
            .setCategory(if (reminder) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
        notification.quickAction?.let { label -> builder.addAction(0, label, logAction(notification)) }
        // CMB-05: a combined goal can name a personal goal, so it is hidden the same way.
        if (notification.domain == TrackingDomain.CUSTOM || notification.domain == TrackingDomain.COMBINED) {
            builder.hideOnLockScreen(channel)
        }
        return builder.build()
    }

    /**
     * SEC-08: personal goal names are free text ("Take <medication>"), so on a locked screen the reminder shows only
     * "Personal reminder". Limits and fitness keep Android's default; the user can hide all content system-wide.
     */
    private fun NotificationCompat.Builder.hideOnLockScreen(channel: String): NotificationCompat.Builder =
        setVisibility(
            NotificationCompat.VISIBILITY_PRIVATE,
        ).setPublicVersion(
            NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification_goal)
                .setContentTitle(context.getString(R.string.notification_public_personal))
                .build(),
        )

    /** CUS-09 (D4): "Done" / "+1 glass" logs in the background ([GoalLogReceiver]) without opening the app. */
    private fun logAction(notification: RuleNotification): PendingIntent {
        val intent = Intent(context, GoalLogReceiver::class.java)
            .setAction(GoalLogReceiver.ACTION_LOG)
            .putExtra(GoalLogReceiver.EXTRA_RULE_ID, notification.ruleId)
            .putExtra(GoalLogReceiver.EXTRA_NOTIFICATION_ID, notification.notificationId)
            .putExtra(GoalLogReceiver.EXTRA_TOKEN, notification.keys.first())
        return PendingIntent.getBroadcast(
            context,
            notification.notificationId,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** Opens the app on the Goals tab of the notification's area (FIT-13). */
    private fun openGoals(domain: TrackingDomain): PendingIntent? =
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            it.putExtra(EXTRA_OPEN_GOALS, domain.name).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            PendingIntent.getActivity(
                context,
                domain.ordinal,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

    companion object {
        const val CHANNEL_LIMITS = NotificationChannelIds.LIMITS
        const val CHANNEL_GOALS = NotificationChannelIds.GOALS
        const val CHANNEL_FITNESS = NotificationChannelIds.FITNESS
        const val CHANNEL_PERSONAL = NotificationChannelIds.PERSONAL
        const val CHANNEL_ACHIEVEMENTS = NotificationChannelIds.ACHIEVEMENTS

        /** The "Achievements" channel; [AchievementNotifier] creates it too. */
        fun achievementsChannel(context: Context) = NotificationChannel(
            CHANNEL_ACHIEVEMENTS,
            context.getString(R.string.channel_achievements),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.channel_achievements_description) }

        /** The "Logged." confirmation goes away by itself after a minute. */
        private const val LOGGED_TIMEOUT_MS = 60_000L

        /** Intent extra read by MainActivity: the TrackingDomain name whose Goals tab to open. */
        const val EXTRA_OPEN_GOALS = "com.vkoukoutsas.taskmonium.OPEN_GOALS"
    }
}
