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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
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
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.ui.bucketLabel
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import com.vkoukoutsas.taskmonium.core.ui.formatAmount
import com.vkoukoutsas.taskmonium.core.ui.formatChange
import com.vkoukoutsas.taskmonium.core.ui.formatDuration
import com.vkoukoutsas.taskmonium.core.ui.formatDurationForAccessibility
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import com.vkoukoutsas.taskmonium.core.ui.openHealthConnectInStore
import com.vkoukoutsas.taskmonium.core.ui.periodTitle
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
            title = stringResource(R.string.fitness_get_hc),
            body = stringResource(R.string.fitness_get_hc_body),
            actionLabel = stringResource(R.string.fitness_get_hc),
            onAction = { openHealthConnectInStore(context) },
            modifier = modifier,
        )

        HealthAvailability.UPDATE_REQUIRED -> EmptyState(
            icon = Icons.Outlined.CloudDownload,
            title = stringResource(R.string.fitness_update_hc),
            body = stringResource(R.string.fitness_update_hc_body),
            actionLabel = stringResource(R.string.fitness_update),
            onAction = { openHealthConnectInStore(context) },
            modifier = modifier,
        )

        HealthAvailability.UNSUPPORTED -> EmptyState(
            icon = Icons.Outlined.LinkOff,
            title = stringResource(R.string.fitness_hc_unavailable),
            body = stringResource(R.string.fitness_hc_unavailable_body),
            modifier = modifier,
        )

        HealthAvailability.AVAILABLE -> EmptyState(
            icon = Icons.AutoMirrored.Outlined.DirectionsWalk,
            title = stringResource(R.string.fitness_connect_title),
            body = stringResource(R.string.fitness_connect_body),
            actionLabel = stringResource(R.string.fitness_connect),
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
            val res = LocalResources.current
            val text = status.disconnectedAt
                ?.let { res.getString(R.string.fitness_not_connected_since, shortDay(res, it)) }
                ?: res.getString(R.string.fitness_not_connected)
            Banner(Icons.Outlined.LinkOff, text, stringResource(R.string.fitness_reconnect), onConnect)
        }

        !permissions.steps || !permissions.exercise -> item(key = "banner-partial") {
            val missing = if (!permissions.steps) {
                R.string.fitness_steps_not_allowed
            } else {
                R.string.fitness_exercise_not_allowed
            }
            Banner(Icons.Outlined.Lock, stringResource(missing), stringResource(R.string.fitness_allow), onConnect)
        }

        permissions.backgroundAvailable && !permissions.background -> item(key = "banner-background") {
            Banner(
                Icons.Outlined.Schedule,
                stringResource(R.string.fitness_background_off),
                stringResource(R.string.fitness_allow),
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
            Banner(
                Icons.Outlined.ErrorOutline,
                stringResource(R.string.fitness_sync_failed),
                stringResource(R.string.fitness_retry),
                onRetry,
            )
        }
    }
}

@Composable
private fun ImportProgress(status: FitnessSyncStatus, today: LocalDate) {
    val import = status.import
    val fraction = import.fraction(today)
    val res = LocalResources.current
    val title = import.floor?.let {
        val month = it.format(DateTimeFormatter.ofPattern("MMMM yyyy", currentLocale()))
        res.getString(R.string.fitness_importing_back, month)
    } ?: res.getString(R.string.fitness_importing)
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when {
                    import.pausedByRateLimit -> res.getString(R.string.fitness_import_paused)
                    fraction == null -> title
                    else -> res.getString(R.string.fitness_import_percent, title, (fraction * PERCENT).toInt())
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
                stringResource(R.string.fitness_import_note),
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
    val res = LocalResources.current
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (group == null) {
                Text(
                    summary.steps?.let { formatAmount(res, RuleMetric.STEPS, it) }
                        ?: stringResource(R.string.fitness_no_steps),
                    style = MaterialTheme.typography.displaySmall,
                )
                val detail = buildList {
                    if (state.isCurrent) add(res.getString(R.string.fitness_so_far))
                    summary.stepsDailyAverage?.let {
                        add(res.getString(R.string.fitness_average_day, Amounts.number(it, locale)))
                    }
                    summary.stepsChange?.let { add(res.getString(R.string.fitness_change_day, formatChange(it))) }
                }
                if (detail.isNotEmpty()) Text(detail.joinToString(" · "), color = secondary)
            } else {
                val totals = summary.groups.getValue(group)
                val spokenActive = formatDurationForAccessibility(res, totals.activeMillis)
                Text(
                    formatDuration(totals.activeMillis),
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.semantics { contentDescription = spokenActive },
                )
                Text(
                    formatAmount(res, RuleMetric.ACTIVITY_SESSIONS, totals.sessions.toLong(), group),
                    color = secondary,
                )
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
                contentDescription = "${periodTitle(res, state.period, state.today)}: " +
                    if (group == null) {
                        summary.steps?.let { formatAmount(res, RuleMetric.STEPS, it) }
                            ?: res.getString(R.string.fitness_no_steps_lower)
                    } else {
                        formatDurationForAccessibility(res, summary.groups.getValue(group).activeMillis)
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
    val res = LocalResources.current
    val active = cluster.activeMillisIn(cluster.startMillis, cluster.endMillis)
    val others = cluster.alsoRecordedBy.size
    val extras = listOfNotNull(
        session.steps?.let { formatAmount(res, RuleMetric.STEPS, it) },
        res.getString(R.string.fitness_added_manually).takeIf { session.isManual },
        res.getQuantityString(R.plurals.fitness_also_recorded, others, others).takeIf { others > 0 },
    )
    val details = listOf(formatDuration(active)) + extras
    val name = session.title ?: res.getString(activityNameRes(session.type))
    val whenText = dayAndTime(res, session.startMillis, today)
    // TalkBack speaks the duration in words ("42 minutes") instead of "42m".
    val spokenDuration = formatDurationForAccessibility(res, active)
    val spoken = (listOf("$name · $whenText", spokenDuration) + extras).joinToString(", ")
    ListItem(
        modifier = modifier.semantics(mergeDescendants = true) { contentDescription = spoken },
        leadingContent = { Icon(activityIcon(session.type), contentDescription = null) },
        content = {
            Text("$name · $whenText")
        },
        supportingContent = { Text(details.joinToString(" · ")) },
    )
}

/** "Updated 10:42", or nothing before the first sync. */
@Composable
internal fun SyncStatusLine(status: FitnessSyncStatus, modifier: Modifier = Modifier) {
    val last = status.lastSyncAt ?: return
    Text(
        stringResource(R.string.fitness_updated, formatTimeOfDay(last)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

private const val PERCENT = 100
