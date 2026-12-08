@file:Suppress("TooManyFunctions") // the tile, the ring and their small shared parts

package com.vkoukoutsas.taskmonium.core.ui

import android.content.res.Resources
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.designsystem.theme.UsageColors
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.Amounts
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.Durations
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.shortDate

/** What a tile or the ring needs besides the progress: the target's name and icon. */
data class RuleTileTarget(
    val name: String,
    val packageName: String? = null,
    val categoryColorArgb: Long? = null,
    val isMissing: Boolean = false,
    /** CMB-05: a combined goal's parts, in order; empty for other goals. */
    val parts: List<RuleTilePart> = emptyList(),
)

/**
 * CMB-05: one part of a combined goal on its tile: [label] as it reads in the goal ("5,000 steps", "a ride"),
 * [numbers] so far ("3,200 / 5,000 steps"; null = not measured, never zero) and whether it [met] the goal.
 */
data class RuleTilePart(val label: String, val numbers: String?, val met: Boolean) {
    /** The line on the tile: "✓ a ride", "3,200 / 5,000 steps", "5,000 steps: no data yet". */
    fun line(res: Resources): String = when {
        met -> "✓ $label"
        numbers != null -> numbers
        else -> res.getString(R.string.ui_part_no_data, label)
    }

    /** What TalkBack reads for it: "5,000 steps, 3,200 / 5,000 steps", "a ride, done". */
    fun spoken(res: Resources): String = when {
        met -> res.getString(R.string.ui_part_done, label)
        numbers != null -> "$label, $numbers"
        else -> res.getString(R.string.ui_part_spoken_no_data, label)
    }
}

/** CMB-05: "Reached with a ride", "Either one counts"; null for other goals or other statuses. */
fun combinedStatusText(res: Resources, progress: RuleProgress, parts: List<RuleTilePart>): String? = when {
    parts.isEmpty() -> null

    progress.status == RuleStatus.REACHED -> parts.firstOrNull { it.met }?.let {
        res.getString(R.string.ui_reached_with, it.label)
    }

    progress.status == RuleStatus.ON_TRACK -> res.getString(R.string.ui_status_either_one)

    else -> null
}

/**
 * GOAL-13: one goal or limit as a rounded tile whose background fills with its progress. Goals turn green with a check
 * when reached; limits stay neutral below 80 %, then amber, then red. Paused, not active today and no data are outlined
 * with no fill, so they never look like zero.
 */
@Composable
fun RuleTile(
    progress: RuleProgress,
    target: RuleTileTarget,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** CUS-06: custom goals get a ✓ / + button that logs without opening anything. */
    onQuickLog: (() -> Unit)? = null,
) {
    val res = LocalResources.current
    val look = tileLook(progress)
    val description = tileDescription(res, progress, target.name, target.parts)
    val content: @Composable () -> Unit = {
        TileContent(
            progress,
            target,
            look,
            onQuickLog,
            Modifier.semantics(mergeDescendants = true) {
                contentDescription = description
            },
        )
    }
    val shape = RoundedCornerShape(TILE_CORNER.dp)
    if (look.filled) {
        val accent = look.accent
        // UX-27: the fill slides to its new value; read in the draw phase, so no recomposition per frame.
        val fraction by animateFloatAsState(progress.fraction.coerceIn(0f, 1f), label = "tileFill")
        Card(
            onClick = onClick,
            shape = shape,
            colors = CardDefaults.cardColors(
                containerColor = accent.copy(alpha = BASE_ALPHA).compositeOn(MaterialTheme.colorScheme.surface),
            ),
            modifier = modifier,
        ) {
            Box(
                Modifier.drawBehind {
                    val width = size.width * fraction
                    val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                    drawRect(
                        accent.copy(alpha = FILL_ALPHA),
                        topLeft = Offset(left, 0f),
                        size = Size(width, size.height),
                    )
                },
            ) { content() }
        }
    } else {
        OutlinedCard(
            onClick = onClick,
            shape = shape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = modifier,
        ) { content() }
    }
}

@Composable
private fun TileContent(
    progress: RuleProgress,
    target: RuleTileTarget,
    look: TileLook,
    onQuickLog: (() -> Unit)?,
    modifier: Modifier,
) {
    val res = LocalResources.current
    val dimmed = !look.filled
    val textColor = if (dimmed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    Column(modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .size(PILL_SIZE.dp)
                    .background(look.accent.copy(alpha = PILL_ALPHA), RoundedCornerShape(PILL_CORNER.dp)),
                contentAlignment = Alignment.Center,
            ) {
                // Category dots and app icons keep their own colors; the walker / bike / phone take the accent.
                CompositionLocalProvider(LocalContentColor provides if (dimmed) textColor else look.accent) {
                    RuleTargetIcon(target.packageName, target.categoryColorArgb, target.isMissing, progress.rule.target)
                }
            }
            Text(
                target.name,
                style = MaterialTheme.typography.titleSmall,
                color = textColor,
                maxLines = 2, // UX-25 B: "German learning" fits a half-width tile
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            when {
                onQuickLog != null -> QuickLogButton(progress, target.name, onQuickLog)

                progress.status == RuleStatus.REACHED ->
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = UsageColors.OnTrack)
            }
        }
        if (target.parts.isNotEmpty() && look.showsNumbers) {
            // CMB-05: both parts, the one that met the goal checked.
            target.parts.forEach { part ->
                Text(
                    part.line(res),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = if (part.met) UsageColors.OnTrack else textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else if (look.showsNumbers && !progress.rule.isSingleCheck) {
            Row(verticalAlignment = Alignment.Bottom) {
                FittingNumber(
                    bigNumber(res, progress, progress.used),
                    MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    textColor,
                    Modifier.weight(1f, fill = false),
                )
                Text(
                    " / ${bigNumber(res, progress, progress.targetAmount)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
        }
        Text(
            combinedStatusText(res, progress, target.parts) ?: tileStatusText(res, progress),
            style = MaterialTheme.typography.bodySmall,
            color = if (look.statusColored) look.accent else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * GOAL-14: the main rule of the tab as a large ring: the number in the middle, the target and the period under it, in
 * the same colors as the tiles.
 */
@Composable
fun RuleHeroRing(
    progress: RuleProgress,
    target: RuleTileTarget,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onQuickLog: (() -> Unit)? = null,
    /** GOAL-17: what was added since the tab was last left; drawn as a highlighted end of the arc with "+N". */
    gain: Long? = null,
    /**
     * A11Y-01: true when a parent gives the ring a fixed height (beside the tiles in an `IntrinsicSize.Min` row); large
     * text then scrolls inside the card. In a lazy list (false) the card just grows. This is a parameter, not a
     * `BoxWithConstraints` check, because that can't answer the row's intrinsic-height query and crashed the tab.
     */
    fixedHeight: Boolean = false,
) {
    val res = LocalResources.current
    val look = tileLook(progress)
    val description = tileDescription(res, progress, target.name, target.parts) +
        (gain?.let { ". ${gainText(res, progress, it)}" } ?: "")
    // CMB-04: a combined goal shows its part closest to done.
    val shown = progress.closestPart ?: progress
    val combined = target.parts.isNotEmpty()
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(TILE_CORNER.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = modifier,
    ) {
        // A11Y-01: with a fixed height large text scrolls instead of being clipped by the card; in a lazy list the
        // card just grows, and a scrollable must not be measured with infinite height.
        val scroll = if (fixedHeight) {
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        } else {
            Modifier.fillMaxWidth()
        }
        Column(
            scroll
                .padding(12.dp)
                .semantics(mergeDescendants = true) { contentDescription = description },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            val single = shown.rule.isSingleCheck || (combined && shown === progress)
            HeroRingBody(progress, shown, look, single, gain)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    target.name,
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                onQuickLog?.let { QuickLogButton(progress, target.name, it) }
            }
            Text(
                "${periodTitle(res, progress.rule.period)} · " +
                    (combinedStatusText(res, progress, target.parts) ?: tileStatusText(res, progress)),
                style = LocalTextStyle.current.merge(MaterialTheme.typography.bodySmall),
                color = if (look.statusColored) look.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** GOAL-14 / GOAL-17: the ring with the number in the middle; [gain] is a highlighted end of the arc and "+N". */
@Composable
private fun HeroRingBody(progress: RuleProgress, shown: RuleProgress, look: TileLook, single: Boolean, gain: Long?) {
    val res = LocalResources.current
    // A11Y-01: the ring grows with the font scale (up to RING_MAX_FONT_SCALE) so the numbers inside never clip.
    val ringSize = RING_SIZE.dp * LocalDensity.current.fontScale.coerceIn(1f, RING_MAX_FONT_SCALE)
    Box(Modifier.size(ringSize), contentAlignment = Alignment.Center) {
        val track = look.accent.copy(alpha = RING_TRACK_ALPHA)
        val fullSweep = if (look.showsNumbers) FULL_CIRCLE * progress.fraction.coerceIn(0f, 1f) else 0f
        val sweep by animateFloatAsState(fullSweep, label = "ringSweep")
        val gainSweep = if (look.showsNumbers) gainSweep(progress, gain) else 0f
        val highlight = MaterialTheme.colorScheme.tertiary
        Canvas(Modifier.fillMaxSize()) {
            val stroke = RING_STROKE.dp.toPx()
            val topLeft = Offset(stroke / 2, stroke / 2)
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(track, 0f, FULL_CIRCLE, false, topLeft, arcSize, style = Stroke(stroke))
            if (sweep > 0f) {
                drawArc(
                    look.accent,
                    START_ANGLE,
                    sweep,
                    false,
                    topLeft,
                    arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            val newSweep = minOf(gainSweep, sweep)
            if (newSweep > 0f) {
                val start = START_ANGLE + sweep - newSweep
                drawArc(highlight, start, newSweep, false, topLeft, arcSize, style = Stroke(stroke))
            }
        }
        // UX-25 B: the text stays inside the ring; the number shrinks instead of clipping at 200 %.
        Column(
            Modifier.padding(horizontal = (RING_STROKE + RING_TEXT_INSET).dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FittingNumber(
                when {
                    !look.showsNumbers -> "–"
                    single -> if (progress.status == RuleStatus.REACHED) "✓" else stringResource(R.string.ui_to_do)
                    else -> bigNumber(res, shown, shown.used)
                },
                MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                LocalContentColor.current,
            )
            if (!single) {
                FittingNumber(
                    stringResource(R.string.ui_ring_of_target, bigNumber(res, shown, shown.targetAmount)),
                    MaterialTheme.typography.bodySmall,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (gain != null && look.showsNumbers && !single) {
                FittingNumber(
                    "+${bigNumber(res, progress, gain)}",
                    MaterialTheme.typography.labelMedium,
                    highlight,
                )
            }
        }
    }
}

/** How a tile is drawn for its status. */
private data class TileLook(
    val accent: Color,
    /** Background fill and numbers; false = outlined (paused, not today, no data). */
    val filled: Boolean,
    val showsNumbers: Boolean,
    /** The status line takes the accent (reached, near or over a limit). */
    val statusColored: Boolean,
)

@Composable
private fun tileLook(progress: RuleProgress): TileLook {
    val inactive = progress.status == RuleStatus.PAUSED || progress.status == RuleStatus.NOT_ACTIVE_TODAY
    val accent = when (progress.status) {
        RuleStatus.REACHED -> UsageColors.OnTrack
        RuleStatus.WARNING -> UsageColors.Warning
        RuleStatus.EXCEEDED, RuleStatus.OVERDUE -> UsageColors.Exceeded
        RuleStatus.PAUSED, RuleStatus.NOT_ACTIVE_TODAY -> MaterialTheme.colorScheme.outline
        RuleStatus.ON_TRACK -> targetAccent(progress.rule.target)
    }
    return TileLook(
        accent = accent,
        filled = !inactive && progress.hasData,
        showsNumbers = !inactive && progress.hasData,
        statusColored = progress.status in COLORED_STATUSES,
    )
}

private val COLORED_STATUSES = setOf(RuleStatus.REACHED, RuleStatus.WARNING, RuleStatus.EXCEEDED, RuleStatus.OVERDUE)

/**
 * CUS-06: the quick log button of a custom goal: a check box for done / not done (tap again to undo), "+" for an
 * amount. Its own 48 dp target and TalkBack label; disabled while the goal isn't running.
 */
@Composable
fun QuickLogButton(progress: RuleProgress, name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val target = progress.rule.target as? RuleTarget.Custom ?: return
    val res = LocalResources.current
    val enabled = progress.status != RuleStatus.PAUSED && progress.status != RuleStatus.NOT_ACTIVE_TODAY
    if (target.kind == CustomKind.CHECK) {
        val done = progress.status == RuleStatus.REACHED
        val desc = res.getString(if (done) R.string.ui_mark_not_done else R.string.ui_mark_done, name)
        FilledIconToggleButton(
            checked = done,
            onCheckedChange = { onClick() },
            enabled = enabled,
            modifier = modifier.semantics { contentDescription = desc },
        ) { Icon(Icons.Filled.Check, contentDescription = null) }
    } else {
        val desc = res.getString(R.string.ui_add_step_to, formatAmount(res, progress.rule, target.step.toLong()), name)
        FilledTonalIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.semantics { contentDescription = desc },
        ) { Icon(Icons.Filled.Add, contentDescription = null) }
    }
}

/** The tile's own color while on track: per fitness group, the category's color, primary otherwise. */
@Composable
private fun targetAccent(target: RuleTarget): Color = when (target) {
    is RuleTarget.Fitness -> when {
        target.metric == RuleMetric.STEPS -> MaterialTheme.colorScheme.tertiary
        target.group == ActivityGroup.WALKING_HIKING -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }

    is RuleTarget.Custom -> MaterialTheme.colorScheme.secondary

    else -> MaterialTheme.colorScheme.primary
}

/** Line under the number: the status, or what's left before a limit while it's fine. */
fun tileStatusText(res: Resources, progress: RuleProgress): String = when {
    // CMB-07: the count of days or weeks met is what matters: "3 of 5 days · 4 days left".
    progress.repeat != null -> statusText(res, progress) ?: ""

    progress.status == RuleStatus.ON_TRACK && !progress.hasData -> res.getString(R.string.ui_status_no_data)

    // Custom goals: "Not done yet", "3 glasses to go · due 5 Dec" (CUS-01).
    progress.status == RuleStatus.ON_TRACK && progress.rule.target is RuleTarget.Custom &&
        !progress.rule.type.isCap -> statusText(res, progress) ?: ""

    progress.status == RuleStatus.ON_TRACK && progress.rule.type.isCap ->
        res.getString(R.string.ui_status_left, formatAmount(res, progress.rule, progress.remaining))

    progress.status == RuleStatus.ON_TRACK ->
        res.getString(R.string.ui_status_to_go, formatAmount(res, progress.rule, progress.remaining))

    else -> statusText(res, progress) ?: ""
}

/**
 * One spoken summary: "Steps, 4,235 steps of 5,000 steps, 765 steps to go". CMB-05: a combined goal reads both parts
 * and which one is done: "Steps or Cycling goal, either 5,000 steps, 3,200 / 5,000 steps, or a ride, done, Reached…".
 */
fun tileDescription(
    res: Resources,
    progress: RuleProgress,
    name: String,
    parts: List<RuleTilePart> = emptyList(),
): String {
    val inactive = progress.status == RuleStatus.PAUSED || progress.status == RuleStatus.NOT_ACTIVE_TODAY
    if (parts.isNotEmpty()) {
        val orSep = ", ${res.getString(R.string.ui_or)} "
        val partsText = res.getString(
            R.string.ui_either_prefix,
            res.getString(R.string.ui_either),
            parts.joinToString(orSep) { it.spoken(res) },
        )
        return listOfNotNull(
            res.getString(R.string.ui_named_goal, name),
            partsText.takeIf { !inactive },
            (combinedStatusText(res, progress, parts) ?: tileStatusText(res, progress)).takeIf { it.isNotEmpty() },
        ).joinToString(", ")
    }
    val amounts = if (progress.rule.metric.isTime) {
        res.getString(
            R.string.ui_amount_of_target,
            formatDurationForAccessibility(res, progress.used),
            formatDurationForAccessibility(res, progress.targetAmount),
        )
    } else {
        res.getString(
            R.string.ui_amount_of_target,
            formatAmount(res, progress.rule, progress.used),
            formatAmount(res, progress.rule, progress.targetAmount),
        )
    }
    val kindRes = if (progress.rule.type.alerts) R.string.ui_named_limit else R.string.ui_named_goal
    return listOfNotNull(
        res.getString(kindRes, name),
        amounts.takeIf { !inactive && progress.hasData },
        tileStatusText(res, progress).takeIf { it.isNotEmpty() },
    ).joinToString(", ")
}

/** GOAL-17: the arc of [gain], capped at the full ring like the progress itself. */
internal fun gainSweep(progress: RuleProgress, gain: Long?): Float {
    val target = progress.targetAmount
    val countable = target > 0 && progress.repeat == null
    if (gain == null || gain <= 0 || !countable) return 0f
    val now = (progress.used.toFloat() / target).coerceIn(0f, 1f)
    val before = ((progress.used - gain).toFloat() / target).coerceIn(0f, 1f)
    return FULL_CIRCLE * (now - before)
}

/** GOAL-17: "+1,200 since you last looked" for TalkBack. */
fun gainText(res: Resources, progress: RuleProgress, gain: Long): String =
    res.getString(R.string.ui_gain_since_last_looked, bigNumber(res, progress, gain))

/** "4,235" for counts, "1h 05m" for time: the unit is in the name and the line under it. */
private fun bigNumber(res: Resources, progress: RuleProgress, value: Long): String =
    if (progress.rule.metric.isTime) Durations.format(value) else Amounts.number(value, res.locale)

/** "Today", "This week", "This month", "Until 14 Dec". */
private fun periodTitle(res: Resources, period: RulePeriod): String = when (period) {
    RulePeriod.Daily -> res.getString(R.string.ui_period_today)

    RulePeriod.Weekly -> res.getString(R.string.ui_rule_period_this_week)

    RulePeriod.Monthly -> res.getString(R.string.ui_rule_period_this_month)

    RulePeriod.Yearly -> res.getString(R.string.ui_rule_period_this_year)

    is RulePeriod.Custom -> res.getString(R.string.ui_rule_period_until, shortDate(period.end, res.locale))

    is RulePeriod.Once -> period.due?.let {
        res.getString(R.string.ui_status_due, shortDate(it, res.locale))
    } ?: res.getString(R.string.ui_rule_period_in_total)
}

private fun Color.compositeOn(background: Color): Color {
    val a = alpha
    return Color(
        red = red * a + background.red * (1 - a),
        green = green * a + background.green * (1 - a),
        blue = blue * a + background.blue * (1 - a),
    )
}

private const val TILE_CORNER = 24
private const val PILL_SIZE = 36
private const val PILL_CORNER = 12
private const val BASE_ALPHA = 0.10f
private const val FILL_ALPHA = 0.22f
private const val PILL_ALPHA = 0.18f
private const val RING_SIZE = 132
private const val RING_MAX_FONT_SCALE = 1.6f
private const val RING_STROKE = 12
private const val RING_TEXT_INSET = 4
private const val RING_TRACK_ALPHA = 0.18f
private const val FULL_CIRCLE = 360f
private const val START_ANGLE = -90f
