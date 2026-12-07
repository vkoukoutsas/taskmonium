package com.vkoukoutsas.taskmonium.feature.goals

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.ui.RuleTargetIcon
import com.vkoukoutsas.taskmonium.core.ui.ruleAmountText
import kotlinx.coroutines.launch

/**
 * GOAL-15: the shown tab's goals and limits as one list to put in order: drag a row by its handle, or use the "Move
 * up" / "Move down" actions with TalkBack. The order is saved when a drag ends. The first running rule gets the ring.
 */
@Composable
internal fun ReorderList(items: List<RuleProgressItem>, onSave: (List<Long>) -> Unit, modifier: Modifier = Modifier) {
    val state = remember { ReorderState(items) }
    val save by rememberUpdatedState(onSave)
    val listState = rememberLazyListState()
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    // New progress or names from the view model, but never in the middle of a drag.
    LaunchedEffect(items) { state.update(items) }

    LazyColumn(modifier.fillMaxSize(), state = listState) {
        item(key = "hint") {
            Text(
                stringResource(R.string.goals_reorder_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        items(state.list, key = { it.rule.id }) { item ->
            val index = state.list.indexOf(item)
            val dragging = item.rule.id == state.draggedId
            ListItem(
                colors = ListItemDefaults.colors(
                    containerColor = if (dragging) {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                ),
                leadingContent = {
                    RuleTargetIcon(
                        item.target.packageName,
                        item.target.categoryColorArgb,
                        item.target.isMissing,
                        item.rule.target,
                    )
                },
                content = { Text(item.target.name) },
                supportingContent = { Text(ruleAmountText(item.rule)) },
                trailingContent = {
                    // REV-23: a 48 dp touch target around the 24 dp icon; near an edge the list scrolls along.
                    Box(
                        Modifier.size(HANDLE_SIZE.dp).pointerInput(item.rule.id) {
                            detectDragGestures(
                                onDragStart = { state.draggedId = item.rule.id },
                                onDrag = { change, amount ->
                                    change.consume()
                                    state.drag(amount.y, listState)
                                    val scroll = state.edgeScroll(listState)
                                    if (scroll != 0f) scope.launch { listState.scrollBy(scroll) }
                                },
                                onDragEnd = { state.finish(save) },
                                onDragCancel = { state.finish(save) },
                            )
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.DragHandle, contentDescription = null)
                    }
                },
                modifier = Modifier
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer { translationY = if (dragging) state.dragOffset else 0f }
                    .then(if (dragging) Modifier.shadow(DRAG_ELEVATION.dp) else Modifier.animateItem())
                    .semantics {
                        customActions = listOfNotNull(
                            CustomAccessibilityAction(res.getString(R.string.goals_move_up)) {
                                state.move(index, index - 1)
                                state.finish(save)
                                true
                            }.takeIf { index > 0 },
                            CustomAccessibilityAction(res.getString(R.string.goals_move_down)) {
                                state.move(index, index + 1)
                                state.finish(save)
                                true
                            }.takeIf { index < state.list.lastIndex },
                        )
                    },
            )
        }
    }
}

/** The list as it is being dragged, and the order last saved or received. */
private class ReorderState(initial: List<RuleProgressItem>) {
    var list by mutableStateOf(initial)
        private set
    var draggedId by mutableStateOf<Long?>(null)
    var dragOffset by mutableFloatStateOf(0f)
        private set
    private var savedIds = initial.ids()

    fun update(items: List<RuleProgressItem>) {
        if (draggedId != null) return
        list = items
        savedIds = items.ids()
    }

    fun move(from: Int, to: Int) {
        list = list.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** Swaps the dragged row with a neighbor once it is dragged over half of it. */
    fun drag(deltaY: Float, listState: LazyListState) {
        val id = draggedId ?: return
        dragOffset += deltaY
        val index = list.indexOfFirst { it.rule.id == id }
        val visible = listState.layoutInfo.visibleItemsInfo
        val next = visible.firstOrNull { it.key == list.getOrNull(index + 1)?.rule?.id }
        val previous = visible.firstOrNull { it.key == list.getOrNull(index - 1)?.rule?.id }
        when {
            next != null && dragOffset > next.size / 2f -> {
                move(index, index + 1)
                dragOffset -= next.size
            }

            previous != null && dragOffset < -previous.size / 2f -> {
                move(index, index - 1)
                dragOffset += previous.size
            }
        }
    }

    /**
     * How far to scroll the list while the dragged row is within [EDGE_PX] of the top or bottom edge. The drag offset
     * follows the scroll, so the row stays under the finger.
     */
    fun edgeScroll(listState: LazyListState): Float {
        val info = listState.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.key == draggedId }
        val top = (row?.offset ?: 0) + dragOffset
        val bottom = top + (row?.size ?: 0)
        val delta = when {
            row == null -> 0f
            bottom > info.viewportEndOffset - EDGE_PX -> EDGE_STEP
            top < info.viewportStartOffset + EDGE_PX -> -EDGE_STEP
            else -> 0f
        }
        dragOffset += delta
        return delta
    }

    fun finish(onSave: (List<Long>) -> Unit) {
        draggedId = null
        dragOffset = 0f
        val ids = list.ids()
        if (ids != savedIds) {
            savedIds = ids
            onSave(ids)
        }
    }

    private fun List<RuleProgressItem>.ids() = map { it.rule.id }
}

private const val DRAG_ELEVATION = 8
private const val HANDLE_SIZE = 48
private const val EDGE_PX = 96f
private const val EDGE_STEP = 24f
