package com.vkoukoutsas.taskmonium.feature.fitness

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.Hiking
import androidx.compose.ui.graphics.vector.ImageVector
import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.ui.formatTimeOfDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun activityName(type: ActivityType): String = when (type) {
    ActivityType.WALKING -> "Walk"
    ActivityType.HIKING -> "Hike"
    ActivityType.BIKING -> "Ride"
    ActivityType.BIKING_STATIONARY -> "Static bike"
}

internal fun activityIcon(type: ActivityType): ImageVector = when (type) {
    ActivityType.WALKING -> Icons.AutoMirrored.Outlined.DirectionsWalk
    ActivityType.HIKING -> Icons.Outlined.Hiking
    ActivityType.BIKING, ActivityType.BIKING_STATIONARY -> Icons.AutoMirrored.Outlined.DirectionsBike
}

/** "Today 07:10", "Tue 07:10", "3 Nov 07:10". */
internal fun dayAndTime(millis: Long, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
    val time = Instant.ofEpochMilli(millis).atZone(zone)
    val day = time.toLocalDate()
    val dayText = when {
        day == today -> "Today"
        day == today.minusDays(1) -> "Yesterday"
        day.isAfter(today.minusDays(WEEK_DAYS)) -> time.format(DateTimeFormatter.ofPattern("EEE"))
        else -> time.format(DateTimeFormatter.ofPattern("d MMM"))
    }
    return "$dayText ${formatTimeOfDay(millis, zone)}"
}

internal fun shortDay(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM"))

private const val WEEK_DAYS = 7L
