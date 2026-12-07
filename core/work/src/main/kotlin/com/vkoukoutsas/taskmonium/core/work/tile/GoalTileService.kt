package com.vkoukoutsas.taskmonium.core.work.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.ApplicationScope
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.domain.GoalTileState
import com.vkoukoutsas.taskmonium.core.domain.GoalTileUseCase
import com.vkoukoutsas.taskmonium.core.work.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * CUS-14 (A-CUS-14): a Quick Settings tile that logs one step of a personal goal without opening the app. The goal and
 * its progress are read when the panel opens; a tap logs on the app scope (it outlives the panel) and then refreshes.
 */
@AndroidEntryPoint
class GoalTileService : TileService() {

    @Inject lateinit var goalTile: GoalTileUseCase

    @Inject @ApplicationScope
    lateinit var scope: CoroutineScope

    @Inject
    @Dispatcher(AppDispatchers.IO)
    lateinit var io: CoroutineDispatcher

    override fun onStartListening() {
        super.onStartListening()
        scope.launch(io) { show(goalTile.state()) }
    }

    override fun onClick() {
        super.onClick()
        scope.launch(io) { show(goalTile.log()) }
    }

    private suspend fun show(state: GoalTileState?) = withContext(Dispatchers.Main) {
        val tile = qsTile ?: return@withContext
        if (state == null) {
            tile.state = Tile.STATE_UNAVAILABLE
            tile.label = getString(R.string.goal_tile_label)
            tile.subtitle = getString(R.string.goal_tile_empty)
        } else {
            tile.state = if (state.done) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            tile.label = state.label
            tile.subtitle = state.subtitle
        }
        tile.updateTile()
    }
}
