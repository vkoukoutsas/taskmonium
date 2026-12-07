package com.vkoukoutsas.taskmonium.core.ui

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.model.CategoryUsage
import kotlin.math.roundToInt

/** One part of the breakdown bar. [colorArgb] null = drawn in a neutral color (Uncategorized, more, Other). */
data class BreakdownSegment(
    val label: String,
    val millis: Long,
    val colorArgb: Long?,
    val kind: Kind = Kind.CATEGORY,
    val categoryId: Long? = null,
) {
    enum class Kind { CATEGORY, MORE, UNCATEGORIZED, OTHER }
}

/**
 * DES-05 / CAT-04: the used categories, largest first; past [maxCategories] they are summed as "N more";
 * Uncategorized and Other (not-tracked apps, DNT-08) come last. Unused groups are left out.
 */
fun breakdownSegments(
    res: Resources,
    groups: List<CategoryUsage>,
    otherMillis: Long = 0,
    maxCategories: Int = MAX_CATEGORIES,
): List<BreakdownSegment> {
    val used = groups
        .mapNotNull { g -> g.category?.takeIf { g.foregroundMillis > 0 }?.let { it to g.foregroundMillis } }
        .sortedByDescending { it.second }
    val shown = used.take(maxCategories).map { (category, millis) ->
        BreakdownSegment(category.name, millis, category.colorArgb, categoryId = category.id)
    }
    val rest = used.drop(maxCategories)
    val more = rest.takeIf { it.isNotEmpty() }?.let { r ->
        val label = res.getString(R.string.ui_more_categories, r.size)
        BreakdownSegment(label, r.sumOf { it.second }, null, BreakdownSegment.Kind.MORE)
    }
    val uncategorized = groups.filter { it.category == null }.sumOf { it.foregroundMillis }.takeIf { it > 0 }?.let {
        BreakdownSegment(res.getString(R.string.ui_uncategorized), it, null, BreakdownSegment.Kind.UNCATEGORIZED)
    }
    val other = otherMillis.takeIf { it > 0 }
        ?.let { BreakdownSegment(res.getString(R.string.ui_other), it, null, BreakdownSegment.Kind.OTHER) }
    return shown + listOfNotNull(more, uncategorized, other)
}

/** "Social 45 %, Games 30 %, …" for TalkBack; shares are whole percents of the bar. */
fun breakdownDescription(res: Resources, segments: List<BreakdownSegment>): String {
    val total = segments.sumOf { it.millis }.takeIf { it > 0 } ?: return res.getString(R.string.ui_no_usage)
    return segments.joinToString(", ") {
        res.getString(R.string.ui_share_percent, it.label, (it.millis * PERCENT / total.toDouble()).roundToInt())
    }
}

/** A stacked bar of [segments] with a legend; nothing when there is no usage. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
@Suppress("CyclomaticComplexMethod") // one branch per modifier / semantics case
fun CategoryBreakdownBar(
    segments: List<BreakdownSegment>,
    modifier: Modifier = Modifier,
    onCategoryClick: ((Long?) -> Unit)? = null,
) {
    val total = segments.sumOf { it.millis }
    if (total <= 0) return
    val colors = MaterialTheme.colorScheme
    val res = LocalResources.current
    val description = breakdownDescription(res, segments)
    fun colorOf(segment: BreakdownSegment): Color = when (segment.kind) {
        BreakdownSegment.Kind.CATEGORY -> Color((segment.colorArgb ?: 0).toInt())
        BreakdownSegment.Kind.MORE -> colors.secondary
        BreakdownSegment.Kind.UNCATEGORIZED -> colors.outline
        BreakdownSegment.Kind.OTHER -> colors.outlineVariant
    }
    // A11Y-01: a read-only breakdown is one node that speaks the shares. With clicks, the legend rows are the
    // accessible controls (each speaks its own share and time) and the bar is a decorative, touch-only copy.
    val interactive = onCategoryClick != null && segments.any { it.isNavigableCategory() }
    val containerSemantics = if (interactive) {
        Modifier
    } else {
        Modifier.semantics(mergeDescendants = true) { contentDescription = description }
    }
    Column(
        modifier.then(containerSemantics),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(BAR_HEIGHT.dp)
                .clip(RoundedCornerShape(BAR_HEIGHT.dp / 2))
                .clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            segments.forEach { segment ->
                val weight = segment.millis.toFloat() / total
                if (weight > 0f) {
                    val clickModifier = segmentClickModifier(segment, onCategoryClick)
                    Box(Modifier.weight(weight).fillMaxHeight().background(colorOf(segment)).then(clickModifier))
                }
            }
        }
        FlowRow(
            modifier = if (interactive) Modifier else Modifier.clearAndSetSemantics {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            segments.forEach { segment ->
                val navigable = onCategoryClick != null && segment.isNavigableCategory()
                val spoken = segmentDescription(res, segment, total)
                val rowModifier = when {
                    navigable ->
                        Modifier
                            .clip(RoundedCornerShape(LEGEND_CORNER_DP.dp))
                            .clickable(role = Role.Button, onClick = { onCategoryClick(segment.categoryId) })
                            .clearAndSetSemantics { contentDescription = spoken }

                    interactive -> Modifier.clearAndSetSemantics { contentDescription = spoken }

                    else -> Modifier
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = rowModifier,
                ) {
                    Box(Modifier.size(10.dp).background(colorOf(segment), CircleShape).clearAndSetSemantics {})
                    Text(
                        "${segment.label} ${formatDuration(segment.millis)}",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

/** For TalkBack: "Social 53 %, 1 hour 20 minutes". */
internal fun segmentDescription(res: Resources, segment: BreakdownSegment, total: Long): String {
    val percent = (segment.millis * PERCENT / total.toDouble()).roundToInt()
    val share = res.getString(R.string.ui_share_percent, segment.label, percent)
    return "$share, ${formatDurationForAccessibility(res, segment.millis)}"
}

private fun BreakdownSegment.isNavigableCategory(): Boolean =
    (kind == BreakdownSegment.Kind.CATEGORY && categoryId != null) || kind == BreakdownSegment.Kind.UNCATEGORIZED

/** Touch-only: the bar's segments repeat the legend rows, which carry the semantics. */
private fun segmentClickModifier(segment: BreakdownSegment, onCategoryClick: ((Long?) -> Unit)?): Modifier =
    if (onCategoryClick != null && segment.isNavigableCategory()) {
        Modifier.clickable(role = Role.Button, onClick = { onCategoryClick(segment.categoryId) })
    } else {
        Modifier
    }

private const val MAX_CATEGORIES = 5
private const val BAR_HEIGHT = 16
private const val LEGEND_CORNER_DP = 4
private const val PERCENT = 100
