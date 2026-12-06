package com.vkoukoutsas.taskmonium.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One bar: [value] in any unit, [label] under the bar ("Mon"); an empty label leaves the slot unlabeled. */
data class Bar(val label: String, val value: Float, val highlighted: Boolean = false)

/**
 * Minimal vertical bar chart drawn with Canvas: no charting library needed. Works from 7 bars (a week) to 48
 * (hourly over two days): labels are drawn centered under their bar and may overflow it, so give sparse labels
 * ("0", "6", "12", "18") when there are many bars.
 *
 * UX-05 A: with [valueLabel], a dashed line marks the highest bar and shows its value ("4h 10m"), so the chart gives
 * a scale and not only a shape. The label bands are sized from the measured text, so they grow with the font size
 * instead of clipping (UX-25). Inactive bars use the outline color, which keeps a 3:1 contrast with the surface.
 * [contentDescription] should summarize the data for TalkBack (A11Y-01).
 */
@Composable
fun BarChart(
    bars: List<Bar>,
    contentDescription: String,
    modifier: Modifier = Modifier,
    height: Dp = 140.dp,
    barColor: Color = MaterialTheme.colorScheme.outline,
    highlightColor: Color = MaterialTheme.colorScheme.primary,
    valueLabel: ((Float) -> String)? = null,
) {
    val max = bars.maxOfOrNull { it.value }?.takeIf { it > 0f }
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val lineColor = MaterialTheme.colorScheme.outlineVariant
    val density = LocalDensity.current
    // One line of label text plus a small gap, measured: 18 dp at the default size, about twice that at 200 %.
    val bandHeight = remember(labelStyle, density) {
        with(density) { (textMeasurer.measure("0", labelStyle).size.height.toDp() + LabelGap) }
    }
    val topBand = if (valueLabel != null && max != null) bandHeight else 0.dp
    val maxLabel = max?.let { valueLabel?.invoke(it) }
    Canvas(
        modifier
            .semantics { this.contentDescription = contentDescription }
            .fillMaxWidth()
            .height(topBand + height + bandHeight),
    ) {
        if (bars.isEmpty()) return@Canvas
        val top = topBand.toPx()
        val chartHeight = size.height - top - bandHeight.toPx()
        val baseline = top + chartHeight
        val slot = size.width / bars.size
        val barWidth = slot * if (bars.size > 12) 0.7f else 0.6f
        val radius = minOf(6.dp.toPx(), barWidth / 2)
        val scale = max ?: 1f
        if (maxLabel != null) {
            drawLine(
                color = lineColor,
                start = Offset(0f, top),
                end = Offset(size.width, top),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
            )
            val layout = textMeasurer.measure(maxLabel, labelStyle)
            drawText(layout, topLeft = Offset(size.width - layout.size.width, top - layout.size.height - 1.dp.toPx()))
        }
        bars.forEachIndexed { i, bar ->
            val h = (bar.value / scale) * chartHeight
            if (h > 0f) {
                drawRoundRect(
                    color = if (bar.highlighted) highlightColor else barColor,
                    topLeft = Offset(i * slot + (slot - barWidth) / 2, baseline - h),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(radius, radius),
                )
            }
            if (bar.label.isNotEmpty()) {
                val layout = textMeasurer.measure(bar.label, labelStyle)
                val x = (i * slot + slot / 2 - layout.size.width / 2f)
                    .coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
                drawText(layout, topLeft = Offset(x, baseline + LabelGap.toPx()))
            }
        }
    }
}

private val LabelGap = 2.dp
