package com.vkoukoutsas.taskmonium.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
 * [contentDescription] should summarize the data for TalkBack (A11Y-01).
 */
@Composable
fun BarChart(
    bars: List<Bar>,
    contentDescription: String,
    modifier: Modifier = Modifier,
    height: Dp = 140.dp,
    barColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
    highlightColor: Color = MaterialTheme.colorScheme.primary,
) {
    val max = bars.maxOfOrNull { it.value }?.takeIf { it > 0f } ?: 1f
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    Canvas(
        modifier
            .semantics { this.contentDescription = contentDescription }
            .fillMaxWidth()
            .height(height + LabelArea),
    ) {
        if (bars.isEmpty()) return@Canvas
        val chartHeight = size.height - LabelArea.toPx()
        val slot = size.width / bars.size
        val barWidth = slot * if (bars.size > 12) 0.7f else 0.6f
        val radius = minOf(6.dp.toPx(), barWidth / 2)
        bars.forEachIndexed { i, bar ->
            val h = (bar.value / max) * chartHeight
            if (h > 0f) {
                drawRoundRect(
                    color = if (bar.highlighted) highlightColor else barColor,
                    topLeft = Offset(i * slot + (slot - barWidth) / 2, chartHeight - h),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(radius, radius),
                )
            }
            if (bar.label.isNotEmpty()) {
                val layout = textMeasurer.measure(bar.label, labelStyle)
                val x = (i * slot + slot / 2 - layout.size.width / 2f)
                    .coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
                drawText(layout, topLeft = Offset(x, chartHeight + 2.dp.toPx()))
            }
        }
    }
}

private val LabelArea = 18.dp
