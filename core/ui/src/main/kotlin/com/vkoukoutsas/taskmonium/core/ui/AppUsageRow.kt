package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.designsystem.theme.UsageColors
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.TrackedApp

/**
 * One app in a usage list: icon, name, time, opens, and a bar relative to the most-used app ([fractionOfMax]).
 * [limitBadge] (GOAL-05) marks an app near (WARNING) or over (EXCEEDED) one of its own limits today.
 */
@Composable
fun AppUsageRow(
    usage: AppUsage,
    fractionOfMax: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    limitBadge: RuleStatus? = null,
) {
    val res = LocalResources.current
    val opens = pluralStringResource(R.plurals.ui_opens, usage.sessionCount, usage.sessionCount)
    val badge = when (limitBadge) {
        RuleStatus.WARNING -> stringResource(R.string.ui_near_limit)
        RuleStatus.EXCEEDED -> stringResource(R.string.ui_over_limit)
        else -> null
    }
    ListItem(
        modifier = modifier
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription =
                    listOfNotNull(
                        usage.app.label,
                        formatDurationForAccessibility(res, usage.foregroundMillis),
                        opens,
                        badge,
                    ).joinToString(", ")
            },
        leadingContent = { AppIcon(usage.app.packageName) },
        content = { Text(usage.app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(opens, style = MaterialTheme.typography.bodySmall)
                    badge?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (limitBadge ==
                                RuleStatus.EXCEEDED
                            ) {
                                UsageColors.Exceeded
                            } else {
                                UsageColors.Warning
                            },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { fractionOfMax.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    drawStopIndicator = {},
                )
            }
        },
        trailingContent = {
            Text(formatDurationText(usage.foregroundMillis), style = MaterialTheme.typography.titleMedium)
        },
    )
}

@Preview
@Composable
private fun AppUsageRowPreview() {
    TaskmoniumTheme {
        AppUsageRow(
            usage = AppUsage(TrackedApp("com.example.chat", "Chat"), 75 * 60_000L, 12, 0),
            fractionOfMax = 0.7f,
            onClick = {},
        )
    }
}
