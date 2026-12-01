package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.ui.RuleHeroRing
import com.vkoukoutsas.taskmonium.core.ui.RuleTile
import com.vkoukoutsas.taskmonium.core.ui.RuleTileTarget

/** What a tile does: open the rule (editor, or a custom goal's log sheet) and the quick log of a custom goal. */
internal data class TileClicks(val onOpen: (RuleProgressItem) -> Unit, val onQuickLog: (Long) -> Unit)

/**
 * GOAL-13 / GOAL-14: the ring for the main rule with the two most urgent tiles beside it, then the other tiles in two
 * columns, in pages of [TILES_PER_PAGE] with dots. Custom goals carry a quick ✓ / + button (CUS-06).
 */
@Composable
internal fun GoalTiles(state: GoalsUiState.Success, clicks: TileClicks, modifier: Modifier = Modifier) {
    val hero = state.hero
    val tiles = state.tiles
    val besideHero = if (hero != null) tiles.take(TILES_BESIDE_HERO) else emptyList()
    val rest = tiles.drop(besideHero.size)
    Column(modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(GAP.dp)) {
        if (hero != null) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(GAP.dp)) {
                RuleHeroRing(
                    hero.progress,
                    hero.tileTarget(),
                    onClick = { clicks.onOpen(hero) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onQuickLog = hero.quickLog(clicks),
                )
                if (besideHero.isNotEmpty()) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(GAP.dp)) {
                        besideHero.forEach { Tile(it, clicks, Modifier.weight(1f).fillMaxWidth()) }
                    }
                }
            }
        }
        if (rest.size <= TILES_PER_PAGE) {
            TileGrid(rest, clicks)
        } else {
            val pages = rest.chunked(TILES_PER_PAGE)
            val pagerState = rememberPagerState { pages.size }
            HorizontalPager(pagerState, pageSpacing = GAP.dp, verticalAlignment = Alignment.Top) { page ->
                TileGrid(pages[page], clicks)
            }
            PageDots(pages.size, pagerState.currentPage)
        }
    }
}

@Composable
private fun TileGrid(tiles: List<RuleProgressItem>, clicks: TileClicks) {
    Column(verticalArrangement = Arrangement.spacedBy(GAP.dp)) {
        tiles.chunked(COLUMNS).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(GAP.dp)) {
                row.forEach { Tile(it, clicks, Modifier.weight(1f).fillMaxHeight()) }
                if (row.size < COLUMNS) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Tile(item: RuleProgressItem, clicks: TileClicks, modifier: Modifier) {
    RuleTile(
        item.progress,
        item.tileTarget(),
        onClick = { clicks.onOpen(item) },
        modifier = modifier,
        onQuickLog = item.quickLog(clicks),
    )
}

/** Only custom goals are logged by hand. */
private fun RuleProgressItem.quickLog(clicks: TileClicks): (() -> Unit)? =
    if (domain == TrackingDomain.CUSTOM) ({ clicks.onQuickLog(rule.id) }) else null

/** Which page is shown; swiping is the action, so the dots are hidden from TalkBack. */
@Composable
private fun PageDots(count: Int, current: Int) {
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        repeat(count) { page ->
            val color = if (page == current) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
            Box(Modifier.size(DOT.dp).background(color, CircleShape))
        }
    }
}

private fun RuleProgressItem.tileTarget() =
    RuleTileTarget(target.name, target.packageName, target.categoryColorArgb, target.isMissing)

private const val GAP = 12
private const val COLUMNS = 2
private const val TILES_BESIDE_HERO = 2
internal const val TILES_PER_PAGE = 6
private const val DOT = 8
