package com.vkoukoutsas.taskmonium.feature.goals

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

/** GOAL-06: whether rule notifications can be shown, and how to ask for them. */
data class NotificationPermission(val allowed: Boolean, val request: () -> Unit)

/**
 * Asks for POST_NOTIFICATIONS (Android 13+). UX-22: [askedBefore] is stored, so it survives restarts:
 *  - never asked, or declined once (Android still shows the prompt: its rationale flag is set) → the system prompt;
 *  - declined for good, or turned off in Settings → the app's notification settings, because Android no longer
 *    shows the prompt and the button would otherwise do nothing.
 * [onAsked] stores that the prompt was shown. Re-checked on every resume.
 */
@Composable
internal fun rememberNotificationPermission(askedBefore: Boolean, onAsked: () -> Unit): NotificationPermission {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.notificationsAllowed()) }
    LifecycleResumeEffect(Unit) {
        allowed = context.notificationsAllowed()
        onPauseOrDispose { }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted && context.notificationsAllowed()
        onAsked()
    }
    return NotificationPermission(allowed) {
        val promptPossible = !askedBefore || context.findActivity()?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.POST_NOTIFICATIONS)
        } == true
        // Granted but notifications blocked for the app: only Settings can fix it.
        val blockedInSettings = context.hasPostPermission() && !allowed
        if (!promptPossible || blockedInSettings) {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } else {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

private fun Context.hasPostPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

private fun Context.notificationsAllowed(): Boolean =
    hasPostPermission() && NotificationManagerCompat.from(this).areNotificationsEnabled()

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
