package com.vkoukoutsas.taskmonium.core.ui

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
            FilterChip(
                selected = kind == selected,
                onClick = { onSelect(kind) },
                label = { Text(stringResource(chipLabelRes(kind))) },
            )
        }
    }
}

/** TODAY-06: the timeframe as a dropdown ("Day ▾"); the same choices as [PeriodSelector], in one compact control. */
@Composable
fun PeriodDropdown(selected: PeriodKind, onSelect: (PeriodKind) -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val res = LocalResources.current
    val title = stringResource(R.string.ui_timeframe)
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.semantics { stateDescription = kindMenuLabel(res, selected) },
        ) {
            Text("$title: ${kindMenuLabel(res, selected)}", maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            PeriodKind.entries.forEach { kind ->
                DropdownMenuItem(
                    text = { Text(kindMenuLabel(res, kind)) },
                    onClick = {
                        expanded = false
                        if (kind != selected) onSelect(kind)
                    },
                    trailingIcon = if (kind == selected) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

/** "Last 24 hours", "Last 7 days", "Day", "Week"…: the rolling windows spelled out, the calendar kinds as on chips. */
fun kindMenuLabel(res: Resources, kind: PeriodKind): String = when (kind) {
    PeriodKind.LAST_24H -> res.getString(R.string.ui_period_last_hours, HOURS_24)
    PeriodKind.LAST_48H -> res.getString(R.string.ui_period_last_hours, HOURS_48)
    PeriodKind.LAST_7_DAYS -> res.getString(R.string.ui_period_last_7_days)
    else -> res.getString(chipLabelRes(kind))
}

private const val HOURS_24 = 24
private const val HOURS_48 = 48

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
    val title = periodTitle(LocalResources.current, period, today)
    val labels = periodNavLabels(period.kind)
    Row(modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (labels != null) {
            IconButton(onClick = onPrevious, enabled = canGoBack) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(labels.previous))
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .then(
                    if (onTitleClick != null && labels != null) {
                        Modifier.clickable(onClickLabel = stringResource(labels.choose), onClick = onTitleClick)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = if (labels != null) 0.dp else 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).semantics { heading() },
            )
            if (onTitleClick != null && labels != null) {
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
        }
        if (labels != null) {
            if (!period.isCurrent(today)) {
                AssistChip(onClick = onNow, label = { Text(stringResource(R.string.ui_now)) })
            }
            IconButton(onClick = onNext, enabled = canGoForward) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(labels.next))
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
    val res = LocalResources.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(formatDurationText(stats.totalMillis), style = MaterialTheme.typography.displaySmall)
        val secondary = MaterialTheme.colorScheme.onSurfaceVariant
        Text(
            listOfNotNull(res.getString(R.string.ui_so_far).takeIf { stats.isPartial }, detail)
                .joinToString(" · ")
                .ifEmpty { " " },
            style = MaterialTheme.typography.bodyMedium,
            color = secondary,
        )
        val average = stats.dailyAverageMillis
        val change = stats.changeFraction
        if (average != null || change != null) {
            Text(
                buildList {
                    if (average != null) add(res.getString(R.string.ui_average_per_day, formatDuration(average)))
                    if (change != null) add(changeText(res, change, kind, stats.isPerDayChange))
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
    val res = LocalResources.current
    val locale = res.locale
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
        contentDescription = chartSummary(res, usage, periodTitle(res, usage.period, today)),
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
fun chartSummary(res: Resources, usage: PeriodUsage, title: String): String {
    val spokenTotal = formatDurationForAccessibility(res, usage.stats.totalMillis)
    val total = res.getString(R.string.ui_chart_total, title, spokenTotal)
    val busiest = usage.buckets.maxByOrNull { it.foregroundMillis }?.takeIf { it.foregroundMillis > 0 }
        ?: return total
    return res.getString(
        R.string.ui_chart_busiest,
        total,
        spokenBucket(busiest, usage.period.bucketSize, res.locale),
        formatDurationForAccessibility(res, busiest.foregroundMillis),
    )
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
