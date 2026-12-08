package com.vkoukoutsas.taskmonium.core.ui

import android.content.res.Resources
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CategoryUsage
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * One arc of the donut. Angles are degrees clockwise from 12 o'clock. Outer-ring slices are categories
 * ([packageName] null, [moreCount] 0); inner-ring slices are apps, or "N more apps" ([packageName] null, [moreCount]
 * N) for the small ones of a category, kept inside their category's arc.
 */
data class DonutSlice(
    val groupIndex: Int,
    val startDegrees: Float,
    val sweepDegrees: Float,
    val millis: Long,
    val packageName: String? = null,
    val moreCount: Int = 0,
) {
    val midDegrees: Float get() = startDegrees + sweepDegrees / 2
    operator fun contains(degrees: Float): Boolean = degrees >= startDegrees && degrees < startDegrees + sweepDegrees
}

data class DonutLayout(val totalMillis: Long, val outer: List<DonutSlice>, val inner: List<DonutSlice>) {
    /** The slice under [degrees] (clockwise from 12 o'clock) on the inner or outer ring. */
    fun sliceAt(degrees: Float, innerRing: Boolean): DonutSlice? {
        val angle = ((degrees % FULL_CIRCLE) + FULL_CIRCLE) % FULL_CIRCLE
        return (if (innerRing) inner else outer).firstOrNull { angle in it }
    }
}

/**
 * TODAY-06: the two rings for [groups] (from `GetCategoryUsageUseCase.breakdown`). Each app's arc is its exact share;
 * apps narrower than [minAppSweep] are merged into one "N more apps" arc at the end of their category (a single small
 * app keeps its own arc), so every slice can be seen and tapped.
 */
fun donutLayout(groups: List<CategoryUsage>, minAppSweep: Float = MIN_APP_SWEEP): DonutLayout {
    val total = groups.sumOf { g -> g.apps.sumOf { it.foregroundMillis } }
    if (total <= 0) return DonutLayout(0, emptyList(), emptyList())
    val degreesPerMilli = FULL_CIRCLE / total.toDouble()
    val outer = mutableListOf<DonutSlice>()
    val inner = mutableListOf<DonutSlice>()
    var cursorMillis = 0L
    groups.forEachIndexed { index, group ->
        val groupMillis = group.apps.sumOf { it.foregroundMillis }
        if (groupMillis <= 0) return@forEachIndexed
        val groupStart = cursorMillis
        val (big, small) = group.apps.filter { it.foregroundMillis > 0 }
            .partition { it.foregroundMillis * degreesPerMilli >= minAppSweep }
        val shown = if (small.size == 1) big + small else big
        val merged = if (small.size == 1) emptyList() else small
        shown.forEach { app ->
            inner += DonutSlice(
                index,
                (cursorMillis * degreesPerMilli).toFloat(),
                (app.foregroundMillis * degreesPerMilli).toFloat(),
                app.foregroundMillis,
                packageName = app.app.packageName,
            )
            cursorMillis += app.foregroundMillis
        }
        if (merged.isNotEmpty()) {
            val millis = merged.sumOf { it.foregroundMillis }
            inner += DonutSlice(
                index,
                (cursorMillis * degreesPerMilli).toFloat(),
                (millis * degreesPerMilli).toFloat(),
                millis,
                moreCount = merged.size,
            )
            cursorMillis += millis
        }
        outer += DonutSlice(
            index,
            (groupStart * degreesPerMilli).toFloat(),
            (groupMillis * degreesPerMilli).toFloat(),
            groupMillis,
        )
    }
    return DonutLayout(total, outer, inner)
}

/** For TalkBack: "Social 45 %, 1 hour 20 minutes. Games 30 %, …"; the list below the chart says the same per app. */
fun donutDescription(res: Resources, groups: List<CategoryUsage>): String {
    val total = groups.sumOf { it.foregroundMillis }.takeIf { it > 0 } ?: return res.getString(R.string.ui_no_usage)
    return groups.filter { it.foregroundMillis > 0 }.joinToString(". ") { group ->
        val percent = (group.foregroundMillis * PERCENT / total.toDouble()).roundToInt()
        val name = group.category?.name ?: res.getString(R.string.ui_other)
        res.getString(R.string.ui_share_percent, name, percent) + ", " +
            formatDurationForAccessibility(res, group.foregroundMillis)
    }
}

/**
 * TODAY-06: screen time as a two-ring donut. Outer ring: categories in their colour (Other in a neutral). Inner
 * ring: each category's apps, coloured from their icons (made readable on [background]), with the icon on arcs wide
 * enough for it. The total sits in the middle. Tapping a category arc calls [onCategoryClick] (null = Other), an app
 * arc [onAppClick], an "N more" arc its category.
 */
@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod") // one Canvas plus its icon overlay and hit test
fun UsageDonut(
    groups: List<CategoryUsage>,
    centerText: String,
    onCategoryClick: (Category?) -> Unit,
    onAppClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    background: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    val layout = remember(groups) { donutLayout(groups) }
    if (layout.totalMillis <= 0) return
    val colors = MaterialTheme.colorScheme
    val bg = background.toArgb()
    val res = LocalResources.current
    val description = remember(groups, res) { donutDescription(res, groups) }
    val otherColor = colors.outline
    val moreColor = colors.outlineVariant
    val neutralApp = colors.onSurfaceVariant.copy(alpha = NEUTRAL_ALPHA)
    val outerColors = layout.outer.map { slice ->
        groups[slice.groupIndex].category?.let { Color(IconColors.readableOn(it.colorArgb.toInt(), bg)) } ?: otherColor
    }
    val innerColors = layout.inner.map { slice ->
        val pkg = slice.packageName
        if (pkg == null) {
            moreColor
        } else {
            key(pkg) { rememberAppIconColor(pkg) }?.let { Color(IconColors.readableOn(it, bg)) } ?: neutralApp
        }
    }
    val density = LocalDensity.current
    Box(
        modifier
            .size(DONUT_DP.dp)
            .semantics { contentDescription = description }
            .pointerInput(layout, groups) {
                detectTapGestures { pos ->
                    val center = size.width / 2f
                    val dx = pos.x - center
                    val dy = pos.y - center
                    val r = hypot(dx, dy) / density.density
                    val degrees = Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble())).toFloat()
                    val slice = when (r) {
                        in OUTER_IN_DP..OUTER_OUT_DP -> layout.sliceAt(degrees, innerRing = false)
                        in INNER_IN_DP..INNER_OUT_DP -> layout.sliceAt(degrees, innerRing = true)
                        else -> null
                    } ?: return@detectTapGestures
                    val pkg = slice.packageName
                    if (pkg != null) onAppClick(pkg) else onCategoryClick(groups[slice.groupIndex].category)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            fun ring(slices: List<DonutSlice>, sliceColors: List<Color>, inDp: Float, outDp: Float) {
                val width = (outDp - inDp).dp.toPx()
                val radius = ((inDp + outDp) / 2).dp.toPx()
                val topLeft = Offset(center.x - radius, center.y - radius)
                slices.forEachIndexed { i, slice ->
                    val gap = if (slices.size > 1 && slice.sweepDegrees > 2 * GAP_DEGREES) GAP_DEGREES else 0f
                    drawArc(
                        color = sliceColors[i],
                        startAngle = slice.startDegrees - QUARTER + gap / 2,
                        sweepAngle = slice.sweepDegrees - gap,
                        useCenter = false,
                        topLeft = topLeft,
                        size = Size(radius * 2, radius * 2),
                        style = Stroke(width),
                    )
                }
            }
            ring(layout.outer, outerColors, OUTER_IN_DP, OUTER_OUT_DP)
            ring(layout.inner, innerColors, INNER_IN_DP, INNER_OUT_DP)
        }
        layout.inner.filter { it.packageName != null && it.sweepDegrees >= ICON_MIN_SWEEP }.forEach { slice ->
            val angle = Math.toRadians((slice.midDegrees - QUARTER).toDouble())
            val radius = (INNER_IN_DP + INNER_OUT_DP) / 2
            key(slice.packageName) {
                AppIcon(
                    slice.packageName.orEmpty(),
                    size = ICON_DP.dp,
                    modifier = Modifier
                        .offset {
                            IntOffset((radius * cos(angle)).dp.roundToPx(), (radius * sin(angle)).dp.roundToPx())
                        }
                        .clearAndSetSemantics {},
                )
            }
        }
        FittingNumber(
            centerText,
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier.width(((INNER_IN_DP - CENTER_PADDING_DP) * 2).dp).clearAndSetSemantics {},
        )
    }
}

private const val FULL_CIRCLE = 360f
private const val QUARTER = 90f
private const val MIN_APP_SWEEP = 4f
private const val ICON_MIN_SWEEP = 22f
private const val GAP_DEGREES = 1.2f
private const val DONUT_DP = 260
private const val OUTER_OUT_DP = 130f
private const val OUTER_IN_DP = 104f
private const val INNER_OUT_DP = 100f
private const val INNER_IN_DP = 62f
private const val ICON_DP = 24
private const val CENTER_PADDING_DP = 6f
private const val NEUTRAL_ALPHA = 0.45f
private const val PERCENT = 100
