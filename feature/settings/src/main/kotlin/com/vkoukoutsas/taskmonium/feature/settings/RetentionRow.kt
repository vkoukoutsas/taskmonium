package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.UsageRetention

/** DATA-02: how long screen-time history is kept. A shorter window is confirmed first, since it deletes. */
@Composable
internal fun RetentionRow(current: UsageRetention, onChange: (UsageRetention) -> Unit) {
    var pending by rememberSaveable { mutableStateOf<UsageRetention?>(null) }
    val res = LocalResources.current
    ListItem(
        content = { Text(stringResource(R.string.settings_keep_history)) },
        supportingContent = { Text(retentionSummary(res, current)) },
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        UsageRetention.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = current == option,
                onClick = { if (deletesMore(current, option)) pending = option else onChange(option) },
                shape = SegmentedButtonDefaults.itemShape(index, UsageRetention.entries.size),
            ) { Text(stringResource(retentionLabel(option))) }
        }
    }
    pending?.let { option ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = {
                Text(stringResource(R.string.settings_retention_confirm, stringResource(retentionLabel(option))))
            },
            text = { Text(retentionWarning(res, option)) },
            confirmButton = {
                TextButton(onClick = {
                    onChange(option)
                    pending = null
                }) { Text(stringResource(R.string.settings_delete_older)) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text(stringResource(R.string.settings_cancel)) }
            },
        )
    }
}

@StringRes
internal fun retentionLabel(retention: UsageRetention): Int = when (retention) {
    UsageRetention.FOREVER -> R.string.settings_retention_forever
    UsageRetention.ONE_YEAR -> R.string.settings_retention_year
    UsageRetention.DAYS_90 -> R.string.settings_retention_90
}

internal fun retentionSummary(res: Resources, retention: UsageRetention): String = when (val days = retention.days) {
    null -> res.getString(R.string.settings_retention_kept_forever)
    else -> res.getString(R.string.settings_retention_summary, days)
}

internal fun retentionWarning(res: Resources, retention: UsageRetention): String =
    res.getString(R.string.settings_retention_warning, retention.days ?: 0)

/** True when [next] keeps fewer days than [current]. */
internal fun deletesMore(current: UsageRetention, next: UsageRetention): Boolean {
    val nextDays = next.days
    val currentDays = current.days
    return when {
        nextDays == null -> false
        currentDays == null -> true
        else -> nextDays < currentDays
    }
}
