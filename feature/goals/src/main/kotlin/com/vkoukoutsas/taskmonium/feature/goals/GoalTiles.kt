package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.ui.RuleHeroRing
import com.vkoukoutsas.taskmonium.core.ui.RuleTile
import com.vkoukoutsas.taskmonium.core.ui.RuleTilePart
import com.vkoukoutsas.taskmonium.core.ui.RuleTileTarget
import com.vkoukoutsas.taskmonium.core.ui.combinedPartText
import com.vkoukoutsas.taskmonium.core.ui.progressText

/** What a tile does: open the rule (editor, or a custom goal's log sheet) and the quick log of a custom goal. */
internal data class TileClicks(val onOpen: (RuleProgressItem) -> Unit, val onQuickLog: (Long) -> Unit)

/**
 * GOAL-13 / GOAL-14: the ring for the main goal with the two next tiles beside it, then every other running goal in
 * two columns. UX-14 A (D-5): all tiles in one grid, no pages and no summary card; goals of every area mix. A goal
 * whose area can't be measured right now (no usage access, Health Connect not connected) shows "No data yet" instead
 * of a zero. Custom goals carry a quick ✓ / + button (CUS-06).
 */
@Composable
internal fun GoalTiles(state: GoalsUiState.Success, clicks: TileClicks, modifier: Modifier = Modifier) {
    val res = LocalResources.current
    val hero = state.hero
    val tiles = state.tiles
    // UX-25 C: at a large font size, one tile per row so names and numbers keep their room.
    val columns = tileColumns(LocalDensity.current.fontScale)
    val besideHero = if (hero != null && columns > 1) tiles.take(TILES_BESIDE_HERO) else emptyList()
    val rest = tiles.drop(besideHero.size)
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(GAP.dp)) {
        if (hero != null && columns == 1) {
            RuleHeroRing(
                hero.shownProgress(state),
                hero.tileTarget(res),
                onClick = { clicks.onOpen(hero) },
                modifier = Modifier.fillMaxWidth(),
                onQuickLog = hero.quickLog(clicks),
                gain = state.heroGain,
            )
        } else if (hero != null) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(GAP.dp)) {
                RuleHeroRing(
                    hero.shownProgress(state),
                    hero.tileTarget(res),
                    onClick = { clicks.onOpen(hero) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onQuickLog = hero.quickLog(clicks),
                    gain = state.heroGain,
                    fixedHeight = true,
                )
                if (besideHero.isNotEmpty()) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(GAP.dp)) {
                        besideHero.forEach { Tile(it, state, clicks, res, Modifier.weight(1f).fillMaxWidth()) }
                    }
                }
            }
        }
        rest.chunked(columns).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(GAP.dp)) {
                row.forEach { Tile(it, state, clicks, res, Modifier.weight(1f).fillMaxHeight()) }
                if (row.size < columns) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** UX-25 C: two columns, one from 150 % font size on (Android 14+ scales up to 200 %). */
internal fun tileColumns(fontScale: Float): Int = if (fontScale >= LARGE_FONT_SCALE) 1 else COLUMNS

@Composable
private fun Tile(
    item: RuleProgressItem,
    state: GoalsUiState.Success,
    clicks: TileClicks,
    res: Resources,
    modifier: Modifier,
) {
    RuleTile(
        item.shownProgress(state),
        item.tileTarget(res),
        onClick = { clicks.onOpen(item) },
        modifier = modifier,
        onQuickLog = item.quickLog(clicks),
    )
}

/** GOAL-01: progress of an area that can't be measured is hidden ("No data yet"), never shown as zero. */
private fun RuleProgressItem.shownProgress(state: GoalsUiState.Success): RuleProgress =
    if (state.measured(domain)) progress else progress.copy(hasData = false)

/** Only custom goals are logged by hand. */
private fun RuleProgressItem.quickLog(clicks: TileClicks): (() -> Unit)? =
    if (domain == TrackingDomain.CUSTOM) ({ clicks.onQuickLog(rule.id) }) else null

internal fun RuleProgressItem.tileTarget(res: Resources) = RuleTileTarget(
    target.name,
    target.packageName,
    target.categoryColorArgb,
    target.isMissing,
    parts.map {
        it.tilePart(res)
    },
)

/** CMB-05: "a ride" with ✓ once met, or its numbers so far; no numbers without data (never a zero). */
internal fun RuleProgressItem.tilePart(res: Resources) = RuleTilePart(
    label = combinedPartText(res, rule, target.name),
    numbers = progress.takeIf { it.hasData }?.let { progressText(res, it) },
    met = progress.status == RuleStatus.REACHED,
)

private const val GAP = 12
private const val COLUMNS = 2
private const val TILES_BESIDE_HERO = 2
private const val LARGE_FONT_SCALE = 1.5f
