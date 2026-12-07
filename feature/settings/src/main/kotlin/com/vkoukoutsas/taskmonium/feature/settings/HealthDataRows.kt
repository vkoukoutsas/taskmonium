package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.HealthDataGroup
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthStorage
import com.vkoukoutsas.taskmonium.core.ui.labelRes
import java.text.NumberFormat

/** HCD-12: one type in a group: allowed or not, its import state and what is stored. */
internal data class HealthTypeLine(val type: HealthDataType, val name: String, val text: String)

/** HCD-12: one group in Settings › Fitness & Health Connect, with its types. */
internal data class HealthGroupRow(
    val group: HealthDataGroup,
    val title: String,
    val summary: String,
    val lines: List<HealthTypeLine>,
)

/**
 * HCD-12: the groups this build offers, in order, each with its types. A type that isn't allowed says so; it is never
 * shown as "no data".
 */
internal fun healthGroupRows(
    res: Resources,
    status: FitnessSyncStatus,
    counts: Map<HealthDataType, Int>,
): List<HealthGroupRow> {
    val permissions = status.permissions
    return HealthDataGroup.entries.mapNotNull { group ->
        val types = permissions.offered.filter { it.group == group }.sortedBy { it.ordinal }
        if (types.isEmpty()) return@mapNotNull null
        val allowed = types.count { it in permissions.readable }
        val lines = types.map { type ->
            val text = typeText(res, type, type in permissions.readable, counts[type] ?: 0, status)
            HealthTypeLine(type, res.getString(type.labelRes), text)
        }
        HealthGroupRow(group, res.getString(group.labelRes), groupSummary(res, group, allowed, types.size), lines)
    }
}

/** HCD-12: the "Data read" row: how many offered types are allowed. */
internal fun dataReadSummary(res: Resources, status: FitnessSyncStatus): String {
    val offered = status.permissions.offered.size
    val allowed = status.permissions.offered.count { it in status.permissions.readable }
    return when (allowed) {
        0 -> res.getString(R.string.settings_nothing_allowed)
        offered -> res.getQuantityString(R.plurals.settings_all_types_allowed, offered, offered)
        else -> res.getString(R.string.settings_some_types_allowed, allowed, offered)
    }
}

private fun groupSummary(res: Resources, group: HealthDataGroup, allowed: Int, total: Int): String {
    val state = when (allowed) {
        0 -> res.getString(R.string.settings_not_allowed)

        total -> if (total == 1) {
            res.getString(R.string.settings_allowed)
        } else {
            res.getString(R.string.settings_all_allowed, total)
        }

        else -> res.getString(R.string.settings_some_allowed, allowed, total)
    }
    // HCD-09 (H4): said where it is decided, not only in the privacy policy.
    return if (group == HealthDataGroup.CYCLE) res.getString(R.string.settings_cycle_local, state) else state
}

private fun typeText(
    res: Resources,
    type: HealthDataType,
    allowed: Boolean,
    count: Int,
    status: FitnessSyncStatus,
): String {
    val stored = if (count > 0) storedText(res, type, count) else null
    if (!allowed) {
        val before = stored?.let { res.getString(R.string.settings_kept_from_before, it) }
        return listOfNotNull(res.getString(R.string.settings_not_allowed), before).joinToString(" · ")
    }
    val imported = type in status.importedTypes
    val state = when {
        imported -> null
        status.import.running -> res.getString(R.string.settings_importing)
        else -> res.getString(R.string.settings_waiting_import)
    }
    val data = stored ?: if (imported) res.getString(R.string.settings_none_in_hc) else null
    return listOfNotNull(res.getString(R.string.settings_allowed), state, data).joinToString(" · ")
}

/** "1 night", "1,234 hours with data": the unit follows how the type is stored. */
internal fun storedText(res: Resources, type: HealthDataType, count: Int): String {
    val n = NumberFormat.getIntegerInstance(res.configuration.locales[0]).format(count)
    val id = when (type.storage) {
        HealthStorage.HOURLY -> R.plurals.settings_stored_hours
        HealthStorage.EXERCISE -> R.plurals.settings_stored_sessions
        HealthStorage.SLEEP -> R.plurals.settings_stored_nights
        HealthStorage.RECORD, HealthStorage.SENSITIVE -> R.plurals.settings_stored_entries
    }
    return res.getQuantityString(id, count, n)
}
