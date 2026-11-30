package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * "2h 05m", "45m", "<1m". Compact, fixed style used everywhere a duration is shown.
 * TODO(I18N-01): localized units via plurals/MeasureFormat when translations are added.
 */
fun formatDuration(millis: Long): String {
    val totalMinutes = millis / 60_000
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        millis <= 0 -> "0m"
        totalMinutes == 0L -> "<1m"
        hours == 0L -> "${minutes}m"
        else -> "${hours}h %02dm".format(minutes)
    }
}

/** Applies tabular digits to the displayed duration while preserving the surrounding text style. */
fun formatDurationText(millis: Long, prefix: String = "", suffix: String = ""): AnnotatedString = buildAnnotatedString {
    append(prefix)
    withStyle(SpanStyle(fontFeatureSettings = "tnum")) {
        append(formatDuration(millis))
    }
    append(suffix)
}

/** Spoken form for TalkBack: "2 hours 5 minutes". */
fun formatDurationForAccessibility(millis: Long): String {
    val totalMinutes = millis / 60_000
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return buildList {
        if (hours > 0) add(if (hours == 1L) "1 hour" else "$hours hours")
        if (minutes > 0 || hours == 0L) add(if (minutes == 1L) "1 minute" else "$minutes minutes")
    }.joinToString(" ")
}

/** "14:05" in the device's locale and current zone. */
fun formatTimeOfDay(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(Instant.ofEpochMilli(millis).atZone(zone))
