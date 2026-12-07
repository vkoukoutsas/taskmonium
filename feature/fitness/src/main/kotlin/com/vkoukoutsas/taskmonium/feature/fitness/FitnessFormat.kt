package com.vkoukoutsas.taskmonium.feature.fitness

import android.content.res.Resources
import androidx.annotation.StringRes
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

@StringRes
internal fun activityNameRes(type: ActivityType): Int = when (type) {
    ActivityType.WALKING -> R.string.fitness_walk
    ActivityType.HIKING -> R.string.fitness_hike
    ActivityType.BIKING -> R.string.fitness_ride
    ActivityType.BIKING_STATIONARY -> R.string.fitness_static_bike
}

internal fun activityIcon(type: ActivityType): ImageVector = when (type) {
    ActivityType.WALKING -> Icons.AutoMirrored.Outlined.DirectionsWalk
    ActivityType.HIKING -> Icons.Outlined.Hiking
    ActivityType.BIKING, ActivityType.BIKING_STATIONARY -> Icons.AutoMirrored.Outlined.DirectionsBike
}

/** "Today 07:10", "Tue 07:10", "3 Nov 07:10", in the resources' language. */
internal fun dayAndTime(res: Resources, millis: Long, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
    val time = Instant.ofEpochMilli(millis).atZone(zone)
    val day = time.toLocalDate()
    val clock = formatTimeOfDay(millis, zone)
    val locale = res.configuration.locales[0]
    return when {
        day == today -> res.getString(R.string.fitness_today_at, clock)
        day == today.minusDays(1) -> res.getString(R.string.fitness_yesterday_at, clock)
        day.isAfter(today.minusDays(WEEK_DAYS)) -> "${time.format(DateTimeFormatter.ofPattern("EEE", locale))} $clock"
        else -> "${time.format(DateTimeFormatter.ofPattern("d MMM", locale))} $clock"
    }
}

internal fun shortDay(res: Resources, millis: Long): String = Instant.ofEpochMilli(millis)
    .atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("d MMM", res.configuration.locales[0]))

internal fun hiddenHeader(res: Resources, count: Int): String =
    res.getQuantityString(R.plurals.fitness_hidden_rides, count, count)

@StringRes
internal fun hiddenActionLabel(isHidden: Boolean): Int =
    if (isHidden) R.string.fitness_show_in_totals else R.string.fitness_hide_from_totals

private const val WEEK_DAYS = 7L
