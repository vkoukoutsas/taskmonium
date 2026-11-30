package com.vkoukoutsas.taskmonium.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One bar: [value] in any unit, [label] under the bar ("Mon"). */
data class Bar(val label: String, val value: Float, val highlighted: Boolean = false)

/**
 * Minimal vertical bar chart drawn with Canvas: no charting library needed for a 7-day history.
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
    Column(modifier.semantics { this.contentDescription = contentDescription }) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            if (bars.isEmpty()) return@Canvas
            val slot = size.width / bars.size
            val barWidth = slot * 0.6f
            bars.forEachIndexed { i, bar ->
                val h = (bar.value / max) * size.height
                drawRoundRect(
                    color = if (bar.highlighted) highlightColor else barColor,
                    topLeft = Offset(i * slot + (slot - barWidth) / 2, size.height - h),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            bars.forEach { bar ->
                Text(
                    bar.label,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
