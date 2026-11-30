package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.theme.UsageColors
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleType
import java.time.DayOfWeek

/** Bar and status color: green when reached or on track, amber at 80 %, red over a cap; grey when not measured. */
@Composable
fun ruleStatusColor(progress: RuleProgress): Color = when (progress.status) {
    RuleStatus.REACHED -> UsageColors.OnTrack

    RuleStatus.WARNING -> UsageColors.Warning

    RuleStatus.EXCEEDED -> UsageColors.Exceeded

    RuleStatus.ON_TRACK -> if (progress.rule.type == RuleType.MIN_GOAL) {
        MaterialTheme.colorScheme.primary
    } else {
        UsageColors.OnTrack
    }

    RuleStatus.PAUSED, RuleStatus.NOT_ACTIVE_TODAY -> MaterialTheme.colorScheme.outline
}

/**
 * One goal or limit with today's progress (GOAL-01, DET-05). The target is an app ([packageName]), a category
 * ([categoryColorArgb]) or all screen time (neither). [measured] = false (no usage access) shows no numbers, so missing
 * data never looks like zero use. [note] adds a highlighted line, e.g. "Nearest limit".
 */
@Composable
fun RuleProgressRow(
    progress: RuleProgress,
    targetName: String,
    packageName: String?,
    categoryColorArgb: Long?,
    isMissing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    measured: Boolean = true,
    note: String? = null,
) {
    val status = if (measured) statusText(progress) else "Not measured"
    ListItem(
        modifier = modifier
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = listOfNotNull(
                    targetName,
                    ruleAmountText(progress.rule),
                    "used ${formatDurationForAccessibility(progress.usedMillis)}".takeIf { measured },
                    status,
                    note,
                ).joinToString(", ")
            },
        leadingContent = { RuleTargetIcon(packageName, categoryColorArgb, isMissing) },
        content = { Text(targetName) },
        supportingContent = { RuleProgressDetails(progress, measured, status, note) },
    )
}

/** App icon, category dot, a phone for all screen time, or a broken link for a missing target. */
@Composable
fun RuleTargetIcon(packageName: String?, categoryColorArgb: Long?, isMissing: Boolean) {
    when {
        isMissing && packageName == null -> Icon(Icons.Outlined.LinkOff, contentDescription = null)
        packageName != null -> AppIcon(packageName)
        categoryColorArgb != null -> CategoryDot(categoryColorArgb, size = 24.dp)
        else -> Icon(Icons.Outlined.Smartphone, contentDescription = null, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun RuleProgressDetails(progress: RuleProgress, measured: Boolean, status: String?, note: String?) {
    val rule = progress.rule
    val days = rule.activeDays
        .takeIf { rule.period == RulePeriod.Daily && it.size < DayOfWeek.entries.size }
        ?.let { " · ${activeDaysText(it)}" }
        .orEmpty()
    val dimmed = progress.status == RuleStatus.PAUSED || progress.status == RuleStatus.NOT_ACTIVE_TODAY
    val showProgress = measured && !dimmed
    val color = ruleStatusColor(progress)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(ruleAmountText(rule) + days)
        if (showProgress) {
            LinearProgressIndicator(
                progress = { progress.fraction.coerceIn(0f, 1f) },
                color = color,
                drawStopIndicator = {},
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showProgress) {
                // DES-02: tabular figures for both durations.
                Text(
                    formatDurationText(progress.usedMillis) + formatDurationText(progress.limitMillis, prefix = " of "),
                )
            }
            status?.let { Text(it, color = if (showProgress) color else Color.Unspecified) }
        }
        note?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
    }
}
