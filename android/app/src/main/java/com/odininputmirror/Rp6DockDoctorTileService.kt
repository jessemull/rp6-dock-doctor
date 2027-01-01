package com.odininputmirror

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.MirrorStatus
import com.odininputmirror.domain.model.PadMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Quick Settings switch for this dock's controller. Outside a dock session, or with the app off,
 * the tile is unavailable; a tap during one plays the rest of this dock with the other controller.
 */
class Rp6DockDoctorTileService : TileService() {
    private var listening: Job? = null

    // Follows the supervisor's published state for as long as the panel shows the tile.
    override fun onStartListening() {
        listening?.cancel()
        listening =
            CoroutineScope(Dispatchers.Main.immediate).launch {
                combine(MirrorStateStore.snapshot, MirrorStateStore.problem) { snapshot, problem ->
                    tileState(snapshot?.status, problem)
                }.distinctUntilChanged().collect(::applyState)
            }
    }

    override fun onStopListening() = stopFollowing()

    override fun onDestroy() {
        stopFollowing()
        super.onDestroy()
    }

    private fun stopFollowing() {
        listening?.cancel()
        listening = null
    }

    override fun onClick() {
        val playing = tileState(MirrorStateStore.snapshot.value?.status).playing ?: return
        unlockAndRun {
            startSupervisor(TAG, InputMirrorSupervisorIntents.sessionChoiceIntent(this, playing.other))
        }
    }

    private fun applyState(tile: TileState) {
        qsTile?.apply {
            label = getString(R.string.qs_tile_label)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) subtitle = getString(tile.subtitle)
            state = tile.state
            updateTile()
        }
    }

    private companion object {
        const val TAG = "Rp6DockDoctorTile"
    }
}

/** What the tile shows. [playing] is the controller this dock uses, null when a tap does nothing. */
internal data class TileState(
    val state: Int,
    val subtitle: Int,
    val playing: DockController? = null,
)

internal fun tileState(
    status: MirrorStatus?,
    problem: Int? = null,
): TileState {
    val tile = healthyTileState(status)
    if (problem == null) return tile
    // Never lit while the notification reports a problem; a tap still switches this dock.
    val state = if (tile.state == Tile.STATE_ACTIVE) Tile.STATE_INACTIVE else tile.state
    return tile.copy(state = state, subtitle = problem)
}

private fun healthyTileState(status: MirrorStatus?): TileState {
    val view = status?.supervisor
    return when {
        status != null && !status.masterEnabled -> TileState(Tile.STATE_UNAVAILABLE, R.string.tile_master_off)
        view == null || !view.inDockSession -> TileState(Tile.STATE_UNAVAILABLE, R.string.tile_not_docked)
        else -> {
            val playing = view.sessionChoice ?: status.dockController
            when {
                playing == DockController.BuiltIn -> TileState(Tile.STATE_INACTIVE, R.string.mode_handheld, playing)
                view.padMode == PadMode.Pending -> TileState(Tile.STATE_ACTIVE, R.string.mode_pending, playing)
                else -> TileState(Tile.STATE_ACTIVE, R.string.mode_tv_pad, playing)
            }
        }
    }
}
