package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.model.GoalEntry
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.quickAmount
import com.vkoukoutsas.taskmonium.core.model.shortDate
import com.vkoukoutsas.taskmonium.core.ui.RuleTargetIcon
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import com.vkoukoutsas.taskmonium.core.ui.formatAmount
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import com.vkoukoutsas.taskmonium.core.ui.isSingleCheck
import com.vkoukoutsas.taskmonium.core.ui.progressText
import com.vkoukoutsas.taskmonium.core.ui.statusText
import java.time.LocalDate
import java.util.Locale

/**
 * CUS-07: log a custom goal: −/+, set today's amount, log for yesterday, and the entries of the current window with
 * delete and undo (UX-16). The whole sheet scrolls. The editor is behind "Edit".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LogSheet(
    item: RuleProgressItem,
    entries: List<GoalEntry>,
    today: LocalDate,
    onEvent: (GoalsEvent) -> Unit,
    onEdit: () -> Unit,
    history: GoalHistory? = null,
) {
    val rule = item.rule
    val target = rule.target as? RuleTarget.Custom ?: return
    val res = LocalResources.current
    val locale = currentLocale()
    var setAmount by rememberSaveable { mutableStateOf(false) }
    // UX-16: the last deleted entry, offered back with "Undo" inside the sheet (a snackbar would sit behind it).
    var deleted by remember(rule.id) { mutableStateOf<GoalEntry?>(null) }
    ModalBottomSheet(onDismissRequest = { onEvent(GoalsEvent.ShowLogSheet(null)) }) {
        // Lazy, so every entry of a long week or month can be reached (UX-16).
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Header(item, target, today, onEdit) }
            item { LogControls(item, target, today, onEvent) { setAmount = true } }
            // CUS-11: streak and the last windows.
            history?.let { item { GoalHistoryCard(it, Modifier.padding(horizontal = 16.dp)) } }
            entries(
                res = res,
                locale = locale,
                entries = entries,
                deleted = deleted,
                today = today,
                format = { formatAmount(res, rule, it.toLong()) },
                onDelete = { entry ->
                    deleted = entry
                    onEvent(GoalsEvent.DeleteEntry(entry.uid))
                },
                onUndo = { entry ->
                    deleted = null
                    onEvent(GoalsEvent.RestoreEntry(entry))
                },
            )
        }
    }
    if (setAmount) {
        SetAmountDialog(
            initial = entries.filter { it.day == today }.sumOf { it.amount },
            onSet = { total ->
                onEvent(GoalsEvent.SetTodayTotal(rule.id, total))
                setAmount = false
            },
            onDismiss = { setAmount = false },
        )
    }
}

@Composable
private fun Header(item: RuleProgressItem, target: RuleTarget.Custom, today: LocalDate, onEdit: () -> Unit) {
    val res = LocalResources.current
    ListItem(
        leadingContent = { RuleTargetIcon(null, null, false, target) },
        content = {
            Text(
                item.target.name,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics {
                    heading()
                },
            )
        },
        supportingContent = { statusText(res, item.progress, today)?.let { Text(it) } },
        trailingContent = {
            TextButton(onClick = onEdit) {
                Icon(Icons.Outlined.Edit, contentDescription = null)
                Text(stringResource(R.string.goals_edit), Modifier.padding(start = 8.dp))
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogControls(
    item: RuleProgressItem,
    target: RuleTarget.Custom,
    today: LocalDate,
    onEvent: (GoalsEvent) -> Unit,
    onSetAmount: () -> Unit,
) {
    val res = LocalResources.current
    val rule = item.rule
    val progress = item.progress
    val canLog = progress.window != null && progress.status != RuleStatus.PAUSED
    var yesterdayAdded by remember(rule.id) { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FilledTonalIconButton(
                onClick = { onEvent(GoalsEvent.RemoveLatest(rule.id)) },
                enabled = canLog && progress.used > 0,
            ) { Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.goals_log_remove_last)) }
            Text(
                when {
                    rule.isSingleCheck -> stringResource(
                        if (progress.status == RuleStatus.REACHED) {
                            R.string.goals_log_done
                        } else {
                            R.string.goals_log_not_done
                        },
                    )

                    else -> progressText(res, progress)
                },
                style = MaterialTheme.typography.headlineSmall,
            )
            FilledTonalIconButton(
                onClick = { onEvent(GoalsEvent.Log(rule.id, target.quickAmount)) },
                enabled = canLog,
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = stringResource(
                        R.string.goals_log_add_amount,
                        formatAmount(res, rule, target.quickAmount.toLong()),
                    ),
                )
            }
        }
        FlowRow(Modifier.padding(horizontal = 8.dp)) {
            TextButton(onClick = onSetAmount, enabled = canLog) {
                Text(stringResource(R.string.goals_log_set_today))
            }
            if (canLogYesterday(item, today)) {
                TextButton(
                    onClick = {
                        onEvent(GoalsEvent.Log(rule.id, target.quickAmount, daysAgo = 1))
                        if (progress.window?.contains(today.minusDays(1)) != true) {
                            yesterdayAdded += target.quickAmount
                        }
                    },
                ) {
                    Text(stringResource(R.string.goals_log_for_yesterday))
                }
            }
        }
        if (yesterdayAdded > 0) {
            Text(
                stringResource(
                    R.string.goals_log_logged_yesterday,
                    formatAmount(res, rule, yesterdayAdded.toLong()),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

/** Daily goals and open multi-day windows beyond their first day can backfill yesterday's entry. */
internal fun canLogYesterday(item: RuleProgressItem, today: LocalDate): Boolean {
    val progress = item.progress
    val canLog = progress.window != null && progress.status != RuleStatus.PAUSED
    return canLog && (item.rule.period == RulePeriod.Daily || progress.window?.first?.isBefore(today) == true)
}

@Suppress("LongParameterList") // the list, its undo row and their callbacks
private fun LazyListScope.entries(
    res: Resources,
    locale: Locale,
    entries: List<GoalEntry>,
    deleted: GoalEntry?,
    today: LocalDate,
    format: (Int) -> String,
    onDelete: (GoalEntry) -> Unit,
    onUndo: (GoalEntry) -> Unit,
) {
    item {
        Text(
            stringResource(
                if (entries.isEmpty()) R.string.goals_log_empty else R.string.goals_log_entries_header,
            ),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).semantics { heading() },
        )
    }
    if (deleted != null) {
        item(key = "deleted") {
            ListItem(
                content = { Text(stringResource(R.string.goals_log_deleted_entry, format(deleted.amount))) },
                supportingContent = { Text(whenText(res, locale, deleted, today)) },
                trailingContent = {
                    TextButton(onClick = { onUndo(deleted) }) { Text(stringResource(R.string.goals_undo)) }
                },
            )
        }
    }
    items(entries.take(MAX_ENTRIES_SHOWN), key = { it.uid }) { entry ->
        val whenText = whenText(res, locale, entry, today)
        ListItem(
            content = { Text("+${format(entry.amount)}") },
            supportingContent = { Text(whenText) },
            trailingContent = {
                IconButton(onClick = { onDelete(entry) }) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(
                            R.string.goals_log_delete_entry_desc,
                            format(entry.amount),
                            whenText,
                        ),
                    )
                }
            },
        )
    }
}

private fun whenText(res: Resources, locale: Locale, entry: GoalEntry, today: LocalDate): String {
    val time = formatTimeOfDay(entry.loggedAtMillis)
    return if (entry.day == today) {
        time
    } else {
        res.getString(R.string.goals_log_logged_at, shortDate(entry.day, locale), time)
    }
}

@Composable
private fun SetAmountDialog(initial: Int, onSet: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial.toString()) }
    val value = text.toIntOrNull()?.takeIf { it in 0..MAX_DAY_TOTAL }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.goals_log_set_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { new -> text = new.filter(Char::isDigit).take(MAX_DIGITS) },
                singleLine = true,
                isError = value == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = { Text(stringResource(R.string.goals_log_set_hint)) },
            )
        },
        confirmButton = {
            TextButton(onClick = { value?.let(onSet) }, enabled = value != null) {
                Text(stringResource(R.string.goals_set))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.goals_cancel)) } },
    )
}

private const val MAX_ENTRIES_SHOWN = 50
private const val MAX_DAY_TOTAL = 10_000
private const val MAX_DIGITS = 5
