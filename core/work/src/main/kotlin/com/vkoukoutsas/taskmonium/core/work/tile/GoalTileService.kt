package com.vkoukoutsas.taskmonium.core.work.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.ApplicationScope
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.common.log.AppLog
import com.vkoukoutsas.taskmonium.core.domain.GoalTileState
import com.vkoukoutsas.taskmonium.core.domain.GoalTileUseCase
import com.vkoukoutsas.taskmonium.core.work.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * CUS-14 (A-CUS-14): a Quick Settings tile that logs one step of a personal goal without opening the app. The goal and
 * its progress are read when the panel opens; a tap logs on the app scope (it outlives the panel) and then refreshes.
 *
 * REV-12 / SEC-08: while the device is locked, the tile masks personal goal names and subtitles behind generic text
 * and defers logging behind [unlockAndRun] so a locked device cannot mutate goal logs.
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
        if (isLocked) {
            showLockedSafely()
            return
        }
        launchTileAction("Failed to refresh goal tile") {
            show(goalTile.state())
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { logAndRefresh() }
        } else {
            logAndRefresh()
        }
    }

    private fun logAndRefresh() {
        launchTileAction("Failed to log goal from tile") {
            show(goalTile.log())
        }
    }

    @Suppress("TooGenericExceptionCaught") // tile callbacks run on an app-scoped coroutine; never crash the process
    private fun launchTileAction(message: String, block: suspend () -> Unit) {
        try {
            scope.launch(io) {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.e(TAG, message, e)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, message, e)
        }
    }

    @Suppress("TooGenericExceptionCaught") // tile IPC updates must never crash the process
    private fun showLockedSafely() {
        try {
            showLocked()
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to update locked goal tile", e)
        }
    }

    private fun showLocked() {
        val tile = qsTile ?: return
        tile.state = Tile.STATE_INACTIVE
        tile.label = getString(R.string.goal_tile_locked_label)
        tile.subtitle = getString(R.string.goal_tile_locked_subtitle)
        tile.updateTile()
    }

    private suspend fun show(state: GoalTileState?) = withContext(Dispatchers.Main) {
        if (isLocked) {
            showLocked()
            return@withContext
        }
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

    private companion object {
        const val TAG = "GoalTile"
    }
}
