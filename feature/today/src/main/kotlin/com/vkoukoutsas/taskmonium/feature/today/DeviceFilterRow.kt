package com.vkoukoutsas.taskmonium.feature.today

import android.content.res.Resources
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter

/** DATA-10: This phone · All devices · each imported phone. Goals and limits always count this phone only. */
@Composable
internal fun DeviceFilterRow(choice: DeviceChoice, onSelect: (DeviceFilter) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        deviceOptions(LocalResources.current, choice).forEach { (filter, label) ->
            FilterChip(
                selected = choice.filter == filter,
                onClick = { onSelect(filter) },
                label = { Text(label) },
            )
        }
    }
}

/** The chips in order, with their labels. */
internal fun deviceOptions(res: Resources, choice: DeviceChoice): List<Pair<DeviceFilter, String>> = listOf(
    DeviceFilter.ThisPhone to res.getString(R.string.today_this_phone),
    DeviceFilter.AllDevices to res.getString(R.string.today_all_devices),
) +
    choice.others.map { DeviceFilter.Device(it.id) to it.label.ifBlank { it.id } }
