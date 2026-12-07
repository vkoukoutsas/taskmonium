package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import com.vkoukoutsas.taskmonium.core.ui.progressText
import com.vkoukoutsas.taskmonium.core.ui.statusText
import java.time.LocalDate

/**
 * REV-25: the read-only look at a Screen Time, Fitness or Combined goal, like the log sheet of a Personal goal but
 * without logging. A tap on the tile opens it; the editor is one tap further, behind "Edit".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoalDetailSheet(
    item: RuleProgressItem,
    today: LocalDate,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    history: GoalHistory? = null,
) {
    val res = LocalResources.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                ListItem(
                    content = {
                        Text(
                            item.target.name,
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() },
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
            item {
                Text(
                    progressText(res, item.progress),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
            history?.let { item { GoalHistoryCard(it, Modifier.padding(horizontal = 16.dp)) } }
        }
    }
}
