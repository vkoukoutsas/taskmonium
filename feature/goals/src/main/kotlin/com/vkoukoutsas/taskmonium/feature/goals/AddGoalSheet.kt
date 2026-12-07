package com.vkoukoutsas.taskmonium.feature.goals

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain

/**
 * UX-10 A (D-5 Direction C): "Add" opens this sheet. Each area (Fitness only when turned on) offers a blank goal of
 * its own and the examples of [GoalTemplate]; an example opens the editor prefilled, nothing is saved until Save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddGoalSheet(
    domains: List<TrackingDomain>,
    onDismiss: () -> Unit,
    onBlank: (TrackingDomain) -> Unit,
    onTemplate: (GoalTemplate) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn {
            domains.forEach { domain ->
                item(key = "header-$domain") { SectionHeader(stringResource(domain.areaNameRes)) }
                item(key = "blank-$domain") {
                    ListItem(
                        leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                        content = { Text(stringResource(domain.blankLabelRes)) },
                        modifier = Modifier.clickable { onBlank(domain) },
                    )
                }
                items(GoalTemplate.entries.filter { it.domain == domain }, key = { it.name }) { template ->
                    ListItem(
                        leadingContent = { Icon(domain.icon, contentDescription = null) },
                        content = { Text(stringResource(template.labelRes)) },
                        modifier = Modifier.clickable { onTemplate(template) },
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@get:StringRes
private val TrackingDomain.areaNameRes: Int
    get() = when (this) {
        TrackingDomain.SCREEN_TIME -> R.string.goals_area_screen_time
        TrackingDomain.FITNESS -> R.string.goals_area_fitness
        TrackingDomain.CUSTOM -> R.string.goals_area_personal
        TrackingDomain.COMBINED -> R.string.goals_area_combined
    }

@get:StringRes
private val TrackingDomain.blankLabelRes: Int
    get() = when (this) {
        TrackingDomain.SCREEN_TIME -> R.string.goals_blank_screen_time
        TrackingDomain.FITNESS -> R.string.goals_blank_fitness
        TrackingDomain.CUSTOM -> R.string.goals_blank_personal
        TrackingDomain.COMBINED -> R.string.goals_menu_combine
    }

private val TrackingDomain.icon: ImageVector
    get() = when (this) {
        TrackingDomain.SCREEN_TIME -> Icons.Outlined.PhoneAndroid
        TrackingDomain.FITNESS -> Icons.AutoMirrored.Outlined.DirectionsWalk
        TrackingDomain.CUSTOM -> Icons.Outlined.TaskAlt
        TrackingDomain.COMBINED -> Icons.AutoMirrored.Outlined.AltRoute
    }
