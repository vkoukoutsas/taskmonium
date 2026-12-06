package com.vkoukoutsas.taskmonium.feature.fitness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Hiking
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.component.Bar
import com.vkoukoutsas.taskmonium.core.designsystem.component.BarChart
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.model.ActivityCluster
import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.model.Amounts
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.title
import com.vkoukoutsas.taskmonium.core.ui.bucketLabel
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import com.vkoukoutsas.taskmonium.core.ui.formatChange
import com.vkoukoutsas.taskmonium.core.ui.formatDuration
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import com.vkoukoutsas.taskmonium.core.ui.openHealthConnectInStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Health Connect is missing, too old or unsupported. */
internal fun FitnessSyncStatus.needsHealthConnectApp(): Boolean = availability != HealthAvailability.AVAILABLE

/** Before anything is imported: install, update or connect Health Connect. */
@Composable
internal fun ConnectState(status: FitnessSyncStatus, onConnect: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    when (status.availability) {
        HealthAvailability.NOT_INSTALLED -> EmptyState(
            icon = Icons.Outlined.CloudDownload,
            title = "Get Health Connect",
            body = "Taskmonium reads steps, walks, hikes and rides from Health Connect, where your phone, watch and " +
                "fitness apps keep them.",
            actionLabel = "Get Health Connect",
            onAction = { openHealthConnectInStore(context) },
            modifier = modifier,
        )

        HealthAvailability.UPDATE_REQUIRED -> EmptyState(
            icon = Icons.Outlined.CloudDownload,
            title = "Update Health Connect",
            body = "This version of Health Connect is too old for Taskmonium.",
            actionLabel = "Update",
            onAction = { openHealthConnectInStore(context) },
            modifier = modifier,
        )

        HealthAvailability.UNSUPPORTED -> EmptyState(
            icon = Icons.Outlined.LinkOff,
            title = "Health Connect isn't available",
            body = "This phone or profile has no Health Connect, so fitness can't be tracked here. You can hide " +
                "fitness in Settings.",
            modifier = modifier,
        )

        HealthAvailability.AVAILABLE -> EmptyState(
            icon = Icons.AutoMirrored.Outlined.DirectionsWalk,
            title = "Track steps, walks and rides",
            body = "Taskmonium reads your steps and your walks, hikes and bike rides from Health Connect, where your " +
                "phone, watch and fitness apps keep them. It only reads, and everything stays on this phone. " +
                "Allow “past data” to import your whole history, and “background” for hourly updates and reminders.",
            actionLabel = "Connect Health Connect",
            onAction = onConnect,
            modifier = modifier,
        )
    }
}

/** Disconnected, partial permissions, background off, import progress, failed sync. */
internal fun LazyListScope.statusBanners(
    status: FitnessSyncStatus,
    today: LocalDate,
    onConnect: () -> Unit,
    onRetry: () -> Unit,
) {
    val permissions = status.permissions
    when {
        !status.connected -> item(key = "banner-connect") {
            val since = status.disconnectedAt?.let { " since ${shortDay(it)}" }.orEmpty()
            Banner(
                Icons.Outlined.LinkOff,
                "Not connected$since. Showing the data imported so far.",
                "Reconnect",
                onConnect,
            )
        }

        !permissions.steps || !permissions.exercise -> item(key = "banner-partial") {
            val missing = if (!permissions.steps) "Steps aren't" else "Walks, hikes and rides aren't"
            Banner(Icons.Outlined.Lock, "$missing allowed in Health Connect.", "Allow", onConnect)
        }

        permissions.backgroundAvailable && !permissions.background -> item(key = "banner-background") {
            Banner(
                Icons.Outlined.Schedule,
                "Updates when you open the app. Allow background access for hourly updates and reminders.",
                "Allow",
                onConnect,
            )
        }
    }
    val import = status.import
    if (import.running) {
        item(key = "banner-import") { ImportProgress(status, today) }
    }
    if (status.lastSyncFailed && status.connected) {
        item(key = "banner-failed") {
            Banner(Icons.Outlined.ErrorOutline, "Couldn't read Health Connect.", "Retry", onRetry)
        }
    }
}

@Composable
private fun ImportProgress(status: FitnessSyncStatus, today: LocalDate) {
    val import = status.import
    val fraction = import.fraction(today)
    val back = import.floor?.let { " back to ${it.format(DateTimeFormatter.ofPattern("MMMM yyyy", currentLocale()))}" }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (import.pausedByRateLimit) {
                    "Importing history… paused, continues later"
                } else {
                    "Importing history${back.orEmpty()}" + (fraction?.let { " · ${(it * PERCENT).toInt()} %" } ?: "")
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (fraction != null) {
                LinearProgressIndicator(progress = {
                    fraction
                }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Text(
                "Recent weeks are already here. Older periods fill in as the import goes on.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun Banner(icon: ImageVector, text: String, action: String, onAction: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Icon(icon, contentDescription = null)
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(12.dp))
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

/** Hero number, average and change, and the chart of the selected view. */
@Composable
internal fun FitnessTotalCard(state: FitnessUiState.Success) {
    val summary = state.summary
    val group = state.view.group
    val locale = currentLocale()
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (group == null) {
                Text(
                    summary.steps?.let { Amounts.steps(it, locale) } ?: "No steps",
                    style = MaterialTheme.typography.displaySmall,
                )
                val detail = buildList {
                    if (state.isCurrent) add("so far")
                    summary.stepsDailyAverage?.let { add("avg ${Amounts.number(it, locale)} a day") }
                    summary.stepsChange?.let { add("${formatChange(it)} per day") }
                }
                if (detail.isNotEmpty()) Text(detail.joinToString(" · "), color = secondary)
            } else {
                val totals = summary.groups.getValue(group)
                Text(formatDuration(totals.activeMillis), style = MaterialTheme.typography.displaySmall)
                Text(Amounts.sessions(totals.sessions.toLong(), group, locale), color = secondary)
            }
            val size = state.period.bucketSize
            val count = summary.buckets.size
            BarChart(
                bars = summary.buckets.map { b ->
                    Bar(
                        label = bucketLabel(b.bucket, size, count, locale),
                        value = if (group == null) {
                            (b.steps ?: 0L).toFloat()
                        } else {
                            b.activeMillis.getValue(group).toFloat()
                        },
                        highlighted = b.isCurrent,
                    )
                },
                valueLabel = { max ->
                    if (group == null) Amounts.number(max.toLong(), locale) else formatDuration(max.toLong())
                },
                contentDescription = "${state.period.title(state.today, locale)}: " +
                    if (group == null) {
                        summary.steps?.let { Amounts.steps(it, locale) } ?: "no steps"
                    } else {
                        formatDuration(summary.groups.getValue(group).activeMillis)
                    },
                height = 112.dp,
            )
        }
    }
}

/** "Walk · Tue 07:10 · 42m · 4,980 steps", with other recorders and manual entries. */
@Composable
internal fun ActivityRow(cluster: ActivityCluster, today: LocalDate, modifier: Modifier = Modifier) {
    val session = cluster.primary
    val locale = currentLocale()
    val active = cluster.activeMillisIn(cluster.startMillis, cluster.endMillis)
    val details = listOfNotNull(
        formatDuration(active),
        session.steps?.let { Amounts.steps(it, locale) },
        "Added manually".takeIf { session.isManual },
        cluster.alsoRecordedBy.takeIf { it.isNotEmpty() }?.let { "also recorded by ${it.size} more app(s)" },
    )
    ListItem(
        modifier = modifier.semantics(mergeDescendants = true) {},
        leadingContent = { Icon(activityIcon(session.type), contentDescription = null) },
        content = {
            Text("${session.title ?: activityName(session.type)} · ${dayAndTime(session.startMillis, today)}")
        },
        supportingContent = { Text(details.joinToString(" · ")) },
    )
}

/** "Updated 10:42", or nothing before the first sync. */
@Composable
internal fun SyncStatusLine(status: FitnessSyncStatus, modifier: Modifier = Modifier) {
    val last = status.lastSyncAt ?: return
    Text(
        "Updated ${formatTimeOfDay(last)} from Health Connect",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

private const val PERCENT = 100
