package com.vkoukoutsas.taskmonium.core.ui

import android.content.res.Resources
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.Hiking
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vkoukoutsas.taskmonium.core.designsystem.theme.UsageColors
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import java.time.DayOfWeek

/** Bar and status color: green when reached or on track, amber at 80 %, red over a cap; grey when not measured. */
@Composable
fun ruleStatusColor(progress: RuleProgress): Color = when (progress.status) {
    RuleStatus.REACHED -> UsageColors.OnTrack

    RuleStatus.WARNING -> UsageColors.Warning

    RuleStatus.EXCEEDED, RuleStatus.OVERDUE -> UsageColors.Exceeded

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
    /** CUS-06: e.g. the quick log button of a custom goal. */
    trailing: (@Composable () -> Unit)? = null,
) {
    val res = LocalResources.current
    val status = if (measured) statusText(res, progress) else res.getString(R.string.ui_not_measured)
    ListItem(
        modifier = modifier
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = listOfNotNull(
                    targetName,
                    ruleAmountText(res, progress.rule),
                    res.getString(R.string.ui_used_amount, spokenAmount(res, progress))
                        .takeIf { measured && progress.hasData },
                    status,
                    note,
                ).joinToString(", ")
            },
        leadingContent = { RuleTargetIcon(packageName, categoryColorArgb, isMissing, progress.rule.target) },
        content = { Text(targetName) },
        supportingContent = { RuleProgressDetails(progress, measured, status, note) },
        trailingContent = trailing,
    )
}

/**
 * App icon, category dot, a phone for all screen time, a walker, bike or runner for a fitness goal, a custom goal's
 * emoji (or a check mark), or a broken link for a missing target.
 */
@Composable
fun RuleTargetIcon(packageName: String?, categoryColorArgb: Long?, isMissing: Boolean, target: RuleTarget? = null) {
    when {
        target is RuleTarget.Custom -> target.icon?.takeIf { it.isNotBlank() }?.let { emoji ->
            Text(emoji, fontSize = EMOJI_SIZE.sp, modifier = Modifier.clearAndSetSemantics { })
        } ?: Icon(Icons.Outlined.TaskAlt, contentDescription = null, modifier = Modifier.size(24.dp))

        target is RuleTarget.Combined -> Icon(
            Icons.AutoMirrored.Outlined.AltRoute,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
        )

        target is RuleTarget.Fitness -> Icon(
            fitnessIcon(target),
            contentDescription = null,
            modifier = Modifier.size(24.dp),
        )

        isMissing && packageName == null -> Icon(Icons.Outlined.LinkOff, contentDescription = null)

        packageName != null -> AppIcon(packageName)

        categoryColorArgb != null -> CategoryDot(categoryColorArgb, size = 24.dp)

        else -> Icon(Icons.Outlined.Smartphone, contentDescription = null, modifier = Modifier.size(24.dp))
    }
}

/** Steps and walks: a walker; rides: a bike; any activity: a runner. */
fun fitnessIcon(target: RuleTarget.Fitness): ImageVector = when {
    target.metric == RuleMetric.STEPS -> Icons.AutoMirrored.Outlined.DirectionsWalk
    target.group == ActivityGroup.CYCLING -> Icons.AutoMirrored.Outlined.DirectionsBike
    target.group == ActivityGroup.WALKING_HIKING -> Icons.Outlined.Hiking
    else -> Icons.AutoMirrored.Outlined.DirectionsRun
}

private const val EMOJI_SIZE = 20

private fun spokenAmount(res: Resources, progress: RuleProgress): String = if (progress.rule.metric.isTime) {
    formatDurationForAccessibility(res, progress.used)
} else {
    formatAmount(res, progress.rule, progress.used)
}

@Composable
private fun RuleProgressDetails(progress: RuleProgress, measured: Boolean, status: String?, note: String?) {
    val res = LocalResources.current
    val rule = progress.rule
    val days = rule.activeDays
        .takeIf { rule.period == RulePeriod.Daily && it.size < DayOfWeek.entries.size }
        ?.let { " · ${activeDaysText(res, it)}" }
        .orEmpty()
    val dimmed = progress.status == RuleStatus.PAUSED || progress.status == RuleStatus.NOT_ACTIVE_TODAY
    val showProgress = measured && !dimmed
    // A done / not-done goal shows only its status ("Done", "Not done yet"), no bar or "0 times of 1 time".
    // CMB-05: a combined goal's numbers are its parts', shown on its tile; the row shows its status only.
    val showNumbers = showProgress && !rule.isSingleCheck && rule.target !is RuleTarget.Combined
    val color = ruleStatusColor(progress)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(ruleAmountText(res, rule) + days)
        if (showNumbers) {
            val fraction by animateFloatAsState(progress.fraction.coerceIn(0f, 1f), label = "ruleBar")
            LinearProgressIndicator(
                progress = { fraction },
                color = color,
                drawStopIndicator = {},
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (showNumbers && progress.hasData) {
            // DES-02: tabular figures for the numbers.
            Text(progressText(res, progress), style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
        }
        // The status ("765 steps to go", "Reached") goes on its own line under the numbers, full width.
        status?.let { Text(it, color = if (showProgress) color else Color.Unspecified) }
        note?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
    }
}
