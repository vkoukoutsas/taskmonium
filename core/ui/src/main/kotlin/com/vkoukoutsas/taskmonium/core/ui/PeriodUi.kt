package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.component.Bar
import com.vkoukoutsas.taskmonium.core.designsystem.component.BarChart
import com.vkoukoutsas.taskmonium.core.model.BucketSize
import com.vkoukoutsas.taskmonium.core.model.BucketTotal
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.PeriodStats
import com.vkoukoutsas.taskmonium.core.model.PeriodUsage
import com.vkoukoutsas.taskmonium.core.model.TimeBucket
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.chipLabel
import com.vkoukoutsas.taskmonium.core.model.previousLabel
import com.vkoukoutsas.taskmonium.core.model.title
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** `24h · 48h · 7d · Day · Week · Month · Year` (RANGE-04). Scrolls horizontally on narrow screens. */
@Composable
fun PeriodSelector(selected: PeriodKind, onSelect: (PeriodKind) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PeriodKind.entries.forEach { kind ->
            FilterChip(selected = kind == selected, onClick = { onSelect(kind) }, label = { Text(kind.chipLabel) })
        }
    }
}

/**
 * Title of the period, with ◀ ▶ and a "Now" chip for calendar periods (RANGE-05). Tapping the title opens the
 * period picker (RANGE-07) when [onTitleClick] is given.
 */
@Composable
fun PeriodNavigator(
    period: UsagePeriod,
    today: LocalDate,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onNow: () -> Unit,
    modifier: Modifier = Modifier,
    onTitleClick: (() -> Unit)? = null,
) {
    val title = period.title(today, currentLocale())
    val unit = period.kind.chipLabel.lowercase()
    Row(modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (period.kind.isCalendar) {
            IconButton(onClick = onPrevious, enabled = canGoBack) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous $unit")
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .then(
                    if (onTitleClick != null && period.kind.isCalendar) {
                        Modifier.clickable(onClickLabel = "Choose a $unit", onClick = onTitleClick)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = if (period.kind.isCalendar) 0.dp else 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).semantics { heading() },
            )
            if (onTitleClick != null && period.kind.isCalendar) {
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
        }
        if (period.kind.isCalendar) {
            if (!period.isCurrent(today)) {
                AssistChip(onClick = onNow, label = { Text("Now") })
            }
            IconButton(onClick = onNext, enabled = canGoForward) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next $unit")
            }
        }
    }
}

/**
 * Headline numbers (RANGE-06): total ("so far" while running), apps · opens, daily average and change vs the previous
 * equivalent period.
 */
@Composable
fun PeriodStatsSummary(stats: PeriodStats, kind: PeriodKind, modifier: Modifier = Modifier, detail: String? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(formatDurationText(stats.totalMillis), style = MaterialTheme.typography.displaySmall)
        val secondary = MaterialTheme.colorScheme.onSurfaceVariant
        Text(
            listOfNotNull("so far".takeIf { stats.isPartial }, detail).joinToString(" · ").ifEmpty { " " },
            style = MaterialTheme.typography.bodyMedium,
            color = secondary,
        )
        val average = stats.dailyAverageMillis
        val change = stats.changeFraction
        if (average != null || change != null) {
            Text(
                buildList {
                    if (average != null) add("avg ${formatDuration(average)}/day")
                    if (change != null) {
                        val perDay = if (stats.isPerDayChange) " per day" else ""
                        add("${formatChange(change)}$perDay vs ${kind.previousLabel()}")
                    }
                }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = secondary,
            )
        }
    }
}

/** Chart for a period (RANGE-03): hourly, daily or monthly bars, the current bucket highlighted. */
@Composable
fun PeriodChart(usage: PeriodUsage, today: LocalDate, modifier: Modifier = Modifier, height: Dp = 112.dp) {
    val locale = currentLocale()
    val size = usage.period.bucketSize
    val count = usage.buckets.size
    BarChart(
        bars = usage.buckets.map { b ->
            Bar(
                label = bucketLabel(b.bucket, size, count, locale),
                value = b.foregroundMillis.toFloat(),
                highlighted = b.isCurrent,
            )
        },
        contentDescription = chartSummary(usage, usage.period.title(today, locale), locale),
        modifier = modifier,
        height = height,
        valueLabel = { formatDuration(it.toLong()) },
    )
}

/** Sparse labels so 24–48 hourly or 31 daily bars stay readable: hours 0/6/12/18, days 1/8/15/22/29. */
fun bucketLabel(bucket: TimeBucket, size: BucketSize, bucketCount: Int, locale: Locale): String = when (size) {
    BucketSize.HOUR -> if (bucket.start.hour % HOUR_LABEL_STEP == 0) bucket.start.hour.toString() else ""

    BucketSize.DAY -> if (bucketCount <= DAYS_IN_WEEK) {
        bucket.start.dayOfWeek.getDisplayName(TextStyle.NARROW, locale)
    } else if (bucket.start.dayOfMonth in MONTH_DAY_LABELS) {
        bucket.start.dayOfMonth.toString()
    } else {
        ""
    }

    BucketSize.MONTH -> bucket.start.month.getDisplayName(TextStyle.NARROW, locale)
}

/**
 * TalkBack summary: "Week 48 · 23–29 Nov 2026: 20 hours 5 minutes. Busiest Tuesday 24 November: 4 hours 10 minutes".
 */
fun chartSummary(usage: PeriodUsage, title: String, locale: Locale): String {
    val total = "$title: ${formatDurationForAccessibility(usage.stats.totalMillis)}"
    val busiest = usage.buckets.maxByOrNull { it.foregroundMillis }?.takeIf { it.foregroundMillis > 0 }
        ?: return total
    return "$total. Busiest ${spokenBucket(busiest, usage.period.bucketSize, locale)}: " +
        formatDurationForAccessibility(busiest.foregroundMillis)
}

private fun spokenBucket(bucket: BucketTotal, size: BucketSize, locale: Locale): String = when (size) {
    BucketSize.HOUR -> bucket.bucket.start.dayOfWeek.getDisplayName(TextStyle.FULL, locale) + " " +
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(bucket.bucket.start)

    BucketSize.DAY -> DateTimeFormatter.ofPattern("EEEE d MMMM", locale).format(bucket.bucket.start)

    BucketSize.MONTH -> bucket.bucket.start.month.getDisplayName(TextStyle.FULL, locale)
}

/** "−12 %", "+8 %", "±0 %" (Unicode minus, tabular-friendly). */
fun formatChange(fraction: Double): String {
    val percent = (fraction * 100).roundToInt()
    return when {
        percent > 0 -> "+$percent %"
        percent < 0 -> "−${abs(percent)} %"
        else -> "±0 %"
    }
}

private val MONTH_DAY_LABELS = setOf(1, 8, 15, 22, 29)
private const val HOUR_LABEL_STEP = 6
private const val DAYS_IN_WEEK = 7
