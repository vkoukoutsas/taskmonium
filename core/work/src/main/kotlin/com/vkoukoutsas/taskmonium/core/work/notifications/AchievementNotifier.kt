package com.vkoukoutsas.taskmonium.core.work.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.vkoukoutsas.taskmonium.core.common.notifications.NotificationChannelIds
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.Celebration
import com.vkoukoutsas.taskmonium.core.model.Celebrations
import com.vkoukoutsas.taskmonium.core.work.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * ACH-04 (A7): one notification on the "Achievements" channel for what a run earned (a summary when several land
 * together, as after the first history backfill). Tapping it opens the Achievements page. Goal names can be personal,
 * so a locked screen shows only "Achievement earned" (SEC-08).
 */
class AchievementNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val rules: RuleNotifier,
) {
    /** True when posted; false without permission, so the app celebrates them when it is opened instead. */
    fun post(earned: List<Achievement>): Boolean {
        val celebration = Celebrations.of(earned)
        return when {
            celebration == null -> true
            !rules.canPost() -> false
            else -> notify(celebration)
        }
    }

    private fun notify(celebration: Celebration): Boolean {
        ensureChannel()
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification_goal)
            .setContentTitle(celebration.title)
            .setContentText(celebration.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(celebration.text))
            .setContentIntent(openAchievements())
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification_goal)
                    .setContentTitle(PUBLIC_TITLE)
                    .build(),
            )
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Achievements", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When you earn an achievement for your goals"
            },
        )
    }

    private fun openAchievements(): PendingIntent? =
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            it.putExtra(EXTRA_OPEN_ACHIEVEMENTS, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

    companion object {
        const val CHANNEL = NotificationChannelIds.ACHIEVEMENTS
        const val PUBLIC_TITLE = "Achievement earned"

        /** Intent extra read by MainActivity: open the Achievements page. */
        const val EXTRA_OPEN_ACHIEVEMENTS = "com.vkoukoutsas.taskmonium.OPEN_ACHIEVEMENTS"

        /** One notification, replaced by the next one (it names what is new). */
        private const val NOTIFICATION_ID = 0x0AC4
    }
}
