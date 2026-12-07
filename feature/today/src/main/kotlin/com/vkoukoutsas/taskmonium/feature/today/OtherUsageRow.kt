package com.vkoukoutsas.taskmonium.feature.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.OtherUsage
import com.vkoukoutsas.taskmonium.core.ui.formatDuration

/**
 * DNT-08 / DNT-10: one "Other" row for apps whose detail is no longer stored, expandable to each app's daily-total
 * time. No opens and no app detail: only whole recorded days are kept.
 */
@Composable
internal fun OtherUsageRow(other: OtherUsage, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(modifier) {
        ListItem(
            content = { Text("Other") },
            supportingContent = { Text(otherSupportingText(other)) },
            leadingContent = { Icon(Icons.Outlined.VisibilityOff, contentDescription = null) },
            trailingContent = {
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) "Hide apps" else "Show apps",
                )
            },
            overlineContent = { Text(otherAmountText(other)) },
            modifier = Modifier.clickable { expanded = !expanded },
        )
        if (expanded) {
            other.apps.forEach { app ->
                ListItem(
                    content = { Text(app.displayName, style = MaterialTheme.typography.bodyMedium) },
                    trailingContent = { Text(formatDuration(app.foregroundMillis)) },
                    modifier = Modifier.padding(start = 40.dp),
                )
            }
        }
    }
}

/** "1h 20m"; "≈ 1h 20m" in 24 h / 48 h, where whole days stand in for the window. */
internal fun otherAmountText(other: OtherUsage): String =
    (if (other.isApproximate) "≈ " else "") + formatDuration(other.totalMillis)

internal fun otherSupportingText(other: OtherUsage): String {
    val apps = if (other.apps.size == 1) "1 not-tracked app" else "${other.apps.size} not-tracked apps"
    return if (other.isApproximate) {
        "$apps · whole days, not in the total above"
    } else {
        "$apps · daily totals only"
    }
}
