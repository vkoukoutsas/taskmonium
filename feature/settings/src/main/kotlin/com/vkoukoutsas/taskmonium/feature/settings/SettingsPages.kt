package com.vkoukoutsas.taskmonium.feature.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.ui.compose.android.produceLibraries
import com.mikepenz.aboutlibraries.ui.compose.m3.LibrariesContainer
import com.mikepenz.aboutlibraries.util.withContext
import com.vkoukoutsas.taskmonium.core.common.notifications.NotificationChannelIds
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.designsystem.component.SwitchListItem
import com.vkoukoutsas.taskmonium.core.designsystem.theme.UsageColors
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import com.vkoukoutsas.taskmonium.core.ui.AppLinks
import com.vkoukoutsas.taskmonium.core.ui.openPrivacyPolicy
import com.vkoukoutsas.taskmonium.core.ui.sendFeedback

@Composable
internal fun SettingsPageContent(
    page: SettingsPage,
    state: SettingsUiState.Success,
    onEvent: (SettingsEvent) -> Unit,
    actions: SettingsActions,
) {
    when (page) {
        SettingsPage.TRACKING -> TrackingPage(state, onEvent, actions)

        SettingsPage.NOTIFICATIONS -> NotificationsPage(state, onEvent)

        SettingsPage.FITNESS -> state.fitness?.let {
            HealthConnectSection(it, state.healthCounts, onEvent, actions.onConnectHealth)
        }

        SettingsPage.APPEARANCE -> AppearancePage(state, onEvent)

        SettingsPage.ABOUT -> AboutPage(state, actions.navigation)

        SettingsPage.LICENSES -> Unit // full screen, see SettingsContent
    }
}

@Composable
private fun TrackingPage(state: SettingsUiState.Success, onEvent: (SettingsEvent) -> Unit, actions: SettingsActions) {
    UsageAccessRow(state, actions.onUsageAccessClick)
    NavigationRow(
        "Hidden apps",
        when (state.hiddenAppCount) {
            0 -> "None. Hide an app from its detail screen."
            1 -> "1 app left out of totals · tap to review"
            else -> "${state.hiddenAppCount} apps left out of totals · tap to review"
        },
        actions.navigation.onHiddenAppsClick,
    )
    // DNT-06: unlike hidden apps, these have no detail left.
    NavigationRow("Not tracked apps", "Apps whose sessions are not stored", actions.navigation.onNotTrackedAppsClick)
    // TODO(SET-05): day starts at (e.g. 04:00 for night owls).
    ListItem(
        content = { Text("Weeks") },
        supportingContent = {
            Text(
                when (state.preferences.weekStart) {
                    WeekStart.ISO -> "Start on Monday, ISO 8601 week numbers"
                    WeekStart.LOCALE -> "First day and week numbers follow your language and region"
                },
            )
        },
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        WeekStart.entries.forEachIndexed { index, weekStart ->
            SegmentedButton(
                selected = state.preferences.weekStart == weekStart,
                onClick = { onEvent(SettingsEvent.SetWeekStart(weekStart)) },
                shape = SegmentedButtonDefaults.itemShape(index, WeekStart.entries.size),
            ) {
                Text(
                    when (weekStart) {
                        WeekStart.ISO -> "ISO (Monday)"
                        WeekStart.LOCALE -> "Follow my locale"
                    },
                )
            }
        }
    }
    RetentionRow(state.preferences.usageRetention) { onEvent(SettingsEvent.SetUsageRetention(it)) }
}

/** One notification channel as Settings › Notifications shows it. */
internal data class ChannelRow(val id: String, val title: String, val description: String)

/** UX-19: the channels in the order of the page; fitness only while fitness is shown. */
internal fun notificationChannelRows(fitnessShown: Boolean): List<ChannelRow> = listOfNotNull(
    ChannelRow(NotificationChannelIds.LIMITS, "Limits", "When an app, category or all screen time gets close"),
    ChannelRow(NotificationChannelIds.GOALS, "Goal reminders", "A daily reminder while a screen-time goal is open"),
    ChannelRow(NotificationChannelIds.PERSONAL, "Personal reminders", "For the personal goals you set a reminder on"),
    ChannelRow(NotificationChannelIds.FITNESS, "Fitness reminders", "Step and activity goals, and reached goals")
        .takeIf { fitnessShown },
    ChannelRow(NotificationChannelIds.ACHIEVEMENTS, "Achievements", "When you earn an achievement for your goals"),
)

/**
 * UX-19: where to stop or change notifications. Each kind is an Android channel; its row shows whether it is on and
 * opens Android's page for it. Which goals alert is set in each goal's editor.
 */
@Composable
private fun NotificationsPage(state: SettingsUiState.Success, onEvent: (SettingsEvent) -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { NotificationManagerCompat.from(context) }
    // Re-read the switches when coming back from Android settings.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val appEnabled = remember(resumes) { manager.areNotificationsEnabled() }
    ListItem(
        content = { Text("Notifications") },
        supportingContent = {
            Text(if (appEnabled) "Allowed" else "Off for Taskmonium: no alerts or reminders. Tap to change.")
        },
        leadingContent = {
            if (appEnabled) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = UsageColors.OnTrack)
            } else {
                Icon(Icons.Filled.Error, contentDescription = null, tint = UsageColors.Warning)
            }
        },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        modifier = Modifier.clickable {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        },
    )
    HorizontalDivider()
    SectionHeader("Kinds")
    val fitnessShown = state.fitness?.enabled == true
    notificationChannelRows(fitnessShown).forEach { channel ->
        val off = remember(resumes, channel.id) {
            manager.getNotificationChannelCompat(channel.id)?.importance == NotificationManagerCompat.IMPORTANCE_NONE
        }
        NavigationRow(channel.title, if (off) "Off" else channel.description) {
            context.startActivity(
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, channel.id),
            )
        }
    }
    if (fitnessShown) {
        SwitchListItem(
            title = "Goal reached notifications",
            supportingText = "A notification when a fitness goal is reached",
            checked = state.preferences.celebrateFitnessGoals,
            onCheckedChange = { onEvent(SettingsEvent.SetCelebrateFitness(it)) },
        )
    }
    Text(
        "Which goals alert you is set in each goal: \"Alert me when I get close\" and its reminder.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
private fun AppearancePage(state: SettingsUiState.Success, onEvent: (SettingsEvent) -> Unit) {
    ListItem(content = { Text("Theme") })
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        ThemeMode.entries.forEachIndexed { index, mode ->
            SegmentedButton(
                selected = state.preferences.themeMode == mode,
                onClick = { onEvent(SettingsEvent.SetThemeMode(mode)) },
                shape = SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size),
            ) {
                Text(
                    when (mode) {
                        ThemeMode.SYSTEM -> "System"
                        ThemeMode.LIGHT -> "Light"
                        ThemeMode.DARK -> "Dark"
                    },
                )
            }
        }
    }
    SwitchListItem(
        title = "Dynamic color",
        supportingText = "Use colors from your wallpaper",
        checked = state.preferences.useDynamicColor,
        onCheckedChange = { onEvent(SettingsEvent.SetDynamicColor(it)) },
    )
}

/** PROD-10 / SET-03 / PROD-04 / PROD-11: privacy statement and policy, health note, feedback, version, licenses. */
@Composable
private fun AboutPage(state: SettingsUiState.Success, navigation: SettingsNavigation) {
    val context = LocalContext.current
    SectionHeader("Privacy")
    ListItem(
        content = { Text("Usage is processed on this phone") },
        supportingContent = { Text(PRIVACY_TEXT) },
    )
    NavigationRow("Privacy policy", "What is stored, where, and how to delete it · opens your browser") {
        context.openPrivacyPolicy()
    }
    ListItem(
        content = { Text("Not medical advice") },
        supportingContent = { Text(HEALTH_TEXT) },
    )
    HorizontalDivider()
    SectionHeader("About")
    NavigationRow("Send feedback", "Write to ${AppLinks.FEEDBACK_EMAIL} · opens your mail app") {
        context.sendFeedback(state.appVersion)
    }
    ListItem(content = { Text("Version") }, supportingContent = { Text(state.appVersion) })
    NavigationRow("Open-source licenses", "The libraries Taskmonium is built with") {
        navigation.onPageClick(SettingsPage.LICENSES)
    }
}

/** PROD-10: every library with its license, collected at build time on :app (no network at runtime). */
@Composable
internal fun LicensesPage(contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    val libraries by produceLibraries { context -> Libs.Builder().withContext(context).build() }
    LibrariesContainer(libraries, modifier, contentPadding = contentPadding)
}

internal const val PRIVACY_TEXT =
    "Taskmonium has no account, no server and no internet permission. Steps and activities are only read from " +
        "Health Connect, never changed there. Android may back up your usage and fitness history and settings to " +
        "your Google account, or transfer them to a new phone, depending on your device's backup settings. Backups " +
        "you make under Data & backup go only where you save them."

internal const val HEALTH_TEXT =
    "Screen time, steps and activities are estimates from Android and Health Connect. Goals are for your own " +
        "habits; Taskmonium is not a medical device and gives no medical advice."
