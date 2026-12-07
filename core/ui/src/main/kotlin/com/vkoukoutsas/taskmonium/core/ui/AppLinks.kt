package com.vkoukoutsas.taskmonium.core.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri

/**
 * PROD-04 / PROD-11: the public privacy policy (site/privacy.html on GitHub Pages) and the feedback address. The same
 * policy URL goes into the Play Console and the Health Connect declaration. The app has no internet permission: these
 * hand off to the browser or the mail app.
 */
object AppLinks {
    const val PRIVACY_POLICY = "https://vkoukoutsas.github.io/taskmonium/privacy.html"

    // TODO(PROD-11): replace the placeholder with the dedicated support address once it exists (also in site/).
    const val FEEDBACK_EMAIL = "vkoukoutsas@placeholder.com"

    // The subject and the version line stay English (I18N-01): they are read by the developer, not the user.
    const val FEEDBACK_SUBJECT = "Taskmonium feedback"

    /** The mail body's first lines: only the app and Android version, nothing about usage. */
    fun feedbackBody(appVersion: String, androidRelease: String): String = listOf(
        "",
        "",
        "—",
        "Taskmonium $appVersion · Android $androidRelease",
        "",
    ).joinToString("\n")
}

/** Opens the privacy policy in the browser; a short message when no browser is installed. */
fun Context.openPrivacyPolicy() = startOrTell(Intent(Intent.ACTION_VIEW, AppLinks.PRIVACY_POLICY.toUri()))

/** Opens a new mail to [AppLinks.FEEDBACK_EMAIL] in the mail app the user picks. */
fun Context.sendFeedback(appVersion: String) {
    val intent = Intent(Intent.ACTION_SENDTO, "mailto:".toUri())
        .putExtra(Intent.EXTRA_EMAIL, arrayOf(AppLinks.FEEDBACK_EMAIL))
        .putExtra(Intent.EXTRA_SUBJECT, AppLinks.FEEDBACK_SUBJECT)
        .putExtra(Intent.EXTRA_TEXT, AppLinks.feedbackBody(appVersion, android.os.Build.VERSION.RELEASE))
    startOrTell(intent)
}

private fun Context.startOrTell(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.ui_no_app_can_open, Toast.LENGTH_SHORT).show()
    }
}
