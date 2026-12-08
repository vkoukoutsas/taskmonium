package com.vkoukoutsas.taskmonium.feature.settings

import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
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
    val count = state.hiddenAppCount
    NavigationRow(
        stringResource(R.string.settings_hidden_apps_title),
        if (count == 0) {
            stringResource(R.string.settings_hidden_apps_none)
        } else {
            pluralStringResource(R.plurals.settings_hidden_apps_review, count, count)
        },
        actions.navigation.onHiddenAppsClick,
    )
    // DNT-06: unlike hidden apps, these have no detail left.
    NavigationRow(
        stringResource(R.string.settings_not_tracked_apps),
        stringResource(R.string.settings_not_tracked_apps_summary),
        actions.navigation.onNotTrackedAppsClick,
    )
    // REV-24: recalculating goal history belongs with tracking and goals, not with the backup files.
    GoalHistoryRow(enabled = true)
    // TODO(SET-05): day starts at (e.g. 04:00 for night owls).
    ListItem(
        content = { Text(stringResource(R.string.settings_weeks)) },
        supportingContent = {
            Text(
                when (state.preferences.weekStart) {
                    WeekStart.ISO -> stringResource(R.string.settings_weeks_iso_summary)
                    WeekStart.LOCALE -> stringResource(R.string.settings_weeks_locale_summary)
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
                        WeekStart.ISO -> stringResource(R.string.settings_weeks_iso)
                        WeekStart.LOCALE -> stringResource(R.string.settings_weeks_locale)
                    },
                )
            }
        }
    }
    RetentionRow(state.preferences.usageRetention) { onEvent(SettingsEvent.SetUsageRetention(it)) }
}

/** One notification channel as Settings › Notifications shows it. */
internal data class ChannelRow(val id: String, @StringRes val title: Int, @StringRes val description: Int)

/** UX-19: the channels in the order of the page; fitness only while fitness is shown. */
internal fun notificationChannelRows(fitnessShown: Boolean): List<ChannelRow> = listOfNotNull(
    ChannelRow(
        NotificationChannelIds.LIMITS,
        R.string.settings_channel_limits,
        R.string.settings_channel_limits_summary,
    ),
    ChannelRow(NotificationChannelIds.GOALS, R.string.settings_channel_goals, R.string.settings_channel_goals_summary),
    ChannelRow(
        NotificationChannelIds.PERSONAL,
        R.string.settings_channel_personal,
        R.string.settings_channel_personal_summary,
    ),
    ChannelRow(
        NotificationChannelIds.FITNESS,
        R.string.settings_channel_fitness,
        R.string.settings_channel_fitness_summary,
    ).takeIf { fitnessShown },
    ChannelRow(
        NotificationChannelIds.ACHIEVEMENTS,
        R.string.settings_channel_achievements,
        R.string.settings_channel_achievements_summary,
    ),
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
        content = { Text(stringResource(R.string.settings_notifications)) },
        supportingContent = {
            Text(stringResource(if (appEnabled) R.string.settings_allowed else R.string.settings_notifications_off))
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
            context.startActivityOrNotify(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
            )
        },
    )
    HorizontalDivider()
    SectionHeader(stringResource(R.string.settings_kinds))
    val fitnessShown = state.fitness?.enabled == true
    notificationChannelRows(fitnessShown).forEach { channel ->
        val off = remember(resumes, channel.id) {
            manager.getNotificationChannelCompat(channel.id)?.importance == NotificationManagerCompat.IMPORTANCE_NONE
        }
        NavigationRow(
            stringResource(channel.title),
            stringResource(if (off) R.string.settings_off else channel.description),
        ) {
            val channelIntent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, channel.id)
            val appIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            context.tryStartActivity(channelIntent) || context.startActivityOrNotify(appIntent)
        }
    }
    // GOAL-08: screen-time and combined goals are celebrated too, so the switch no longer depends on fitness.
    SwitchListItem(
        title = stringResource(R.string.settings_goal_reached),
        supportingText = stringResource(R.string.settings_goal_reached_summary),
        checked = state.preferences.celebrateGoals,
        onCheckedChange = { onEvent(SettingsEvent.SetCelebrateGoals(it)) },
    )
    Text(
        stringResource(R.string.settings_notifications_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
private fun AppearancePage(state: SettingsUiState.Success, onEvent: (SettingsEvent) -> Unit) {
    ListItem(content = { Text(stringResource(R.string.settings_theme)) })
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        ThemeMode.entries.forEachIndexed { index, mode ->
            SegmentedButton(
                selected = state.preferences.themeMode == mode,
                onClick = { onEvent(SettingsEvent.SetThemeMode(mode)) },
                shape = SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size),
            ) {
                Text(
                    when (mode) {
                        ThemeMode.SYSTEM -> stringResource(R.string.settings_system)
                        ThemeMode.LIGHT -> stringResource(R.string.settings_light)
                        ThemeMode.DARK -> stringResource(R.string.settings_dark)
                    },
                )
            }
        }
    }
    SwitchListItem(
        title = stringResource(R.string.settings_dynamic_color),
        supportingText = stringResource(R.string.settings_dynamic_color_summary),
        checked = state.preferences.useDynamicColor,
        onCheckedChange = { onEvent(SettingsEvent.SetDynamicColor(it)) },
    )
}

/** PROD-10 / SET-03 / PROD-04 / PROD-11: privacy statement and policy, health note, feedback, version, licenses. */
@Composable
private fun AboutPage(state: SettingsUiState.Success, navigation: SettingsNavigation) {
    val context = LocalContext.current
    SectionHeader(stringResource(R.string.settings_privacy))
    ListItem(
        content = { Text(stringResource(R.string.settings_on_device)) },
        supportingContent = { Text(stringResource(R.string.settings_privacy_text)) },
    )
    NavigationRow(
        stringResource(R.string.settings_privacy_policy),
        stringResource(R.string.settings_privacy_policy_summary),
    ) { context.openPrivacyPolicy() }
    ListItem(
        content = { Text(stringResource(R.string.settings_not_medical)) },
        supportingContent = { Text(stringResource(R.string.settings_health_text)) },
    )
    HorizontalDivider()
    SectionHeader(stringResource(R.string.settings_about_section))
    NavigationRow(
        stringResource(R.string.settings_feedback),
        stringResource(R.string.settings_feedback_summary, AppLinks.FEEDBACK_EMAIL),
    ) { context.sendFeedback(state.appVersion) }
    ListItem(
        content = { Text(stringResource(R.string.settings_version)) },
        supportingContent = { Text(state.appVersion) },
    )
    NavigationRow(stringResource(R.string.settings_licenses), stringResource(R.string.settings_licenses_summary)) {
        navigation.onPageClick(SettingsPage.LICENSES)
    }
}

/** PROD-10: every library with its license, collected at build time on :app (no network at runtime). */
@Composable
internal fun LicensesPage(contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    val libraries by produceLibraries { context -> Libs.Builder().withContext(context).build() }
    LibrariesContainer(libraries, modifier, contentPadding = contentPadding)
}
