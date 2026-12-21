package com.odininputmirror

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.MirrorStatus
import com.odininputmirror.domain.model.PadMode

/**
 * Quick Settings switch for this dock's controller. Outside a dock session, or with the app off,
 * the tile is unavailable; a tap during one plays the rest of this dock with the other controller.
 */
class Rp6DockDoctorTileService : TileService() {
    override fun onStartListening() {
        applyState(tileState(MirrorStateStore.snapshot.value?.status))
    }

    override fun onClick() {
        val playing = tileState(MirrorStateStore.snapshot.value?.status).playing ?: return
        unlockAndRun {
            startSupervisor(TAG, InputMirrorSupervisorIntents.sessionChoiceIntent(this, playing.other))
            Handler(Looper.getMainLooper()).postDelayed({ onStartListening() }, REFRESH_AFTER_TAP_MS)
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
        const val REFRESH_AFTER_TAP_MS = 400L
    }
}

/** What the tile shows. [playing] is the controller this dock uses, null when a tap does nothing. */
internal data class TileState(
    val state: Int,
    val subtitle: Int,
    val playing: DockController? = null,
)

internal fun tileState(status: MirrorStatus?): TileState {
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
