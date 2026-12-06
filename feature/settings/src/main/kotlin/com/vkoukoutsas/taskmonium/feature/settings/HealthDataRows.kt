package com.vkoukoutsas.taskmonium.feature.settings

import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.HealthDataGroup
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthStorage
import com.vkoukoutsas.taskmonium.core.ui.label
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
internal fun healthGroupRows(status: FitnessSyncStatus, counts: Map<HealthDataType, Int>): List<HealthGroupRow> {
    val permissions = status.permissions
    return HealthDataGroup.entries.mapNotNull { group ->
        val types = permissions.offered.filter { it.group == group }.sortedBy { it.ordinal }
        if (types.isEmpty()) return@mapNotNull null
        val allowed = types.count { it in permissions.readable }
        val lines = types.map { type ->
            HealthTypeLine(type, type.label, typeText(type, type in permissions.readable, counts[type] ?: 0, status))
        }
        HealthGroupRow(group, group.label, groupSummary(group, allowed, types.size), lines)
    }
}

/** HCD-12: the "Data read" row: how many offered types are allowed. */
internal fun dataReadSummary(status: FitnessSyncStatus): String {
    val offered = status.permissions.offered.size
    val allowed = status.permissions.offered.count { it in status.permissions.readable }
    return when (allowed) {
        0 -> "Nothing allowed yet"
        offered -> "All $offered types allowed"
        else -> "$allowed of $offered types allowed"
    }
}

private fun groupSummary(group: HealthDataGroup, allowed: Int, total: Int): String {
    val state = when (allowed) {
        0 -> "Not allowed"
        total -> if (total == 1) "Allowed" else "All $total allowed"
        else -> "$allowed of $total allowed"
    }
    // HCD-09 (H4): said where it is decided, not only in the privacy policy.
    return if (group == HealthDataGroup.CYCLE) "$state · kept on this phone only, never backed up" else state
}

private fun typeText(type: HealthDataType, allowed: Boolean, count: Int, status: FitnessSyncStatus): String {
    val stored = if (count > 0) storedText(type, count) else null
    if (!allowed) return listOfNotNull("Not allowed", stored?.let { "$it kept from before" }).joinToString(" · ")
    val imported = type in status.importedTypes
    val state = when {
        imported -> null
        status.import.running -> "Importing"
        else -> "Waiting to import"
    }
    val data = stored ?: if (imported) "None in Health Connect" else null
    return listOfNotNull("Allowed", state, data).joinToString(" · ")
}

/** "1 night", "1,234 hours with data": the unit follows how the type is stored. */
internal fun storedText(type: HealthDataType, count: Int): String {
    val n = NumberFormat.getIntegerInstance().format(count)
    val one = count == 1
    return when (type.storage) {
        HealthStorage.HOURLY -> if (one) "1 hour with data" else "$n hours with data"
        HealthStorage.EXERCISE -> if (one) "1 session" else "$n sessions"
        HealthStorage.SLEEP -> if (one) "1 night" else "$n nights"
        HealthStorage.RECORD, HealthStorage.SENSITIVE -> if (one) "1 entry" else "$n entries"
    }
}
