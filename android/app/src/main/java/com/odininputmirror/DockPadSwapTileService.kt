package com.odininputmirror

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.domain.model.selectExternalController
import com.odininputmirror.domain.mode.ModeController
import com.odininputmirror.domain.model.PadMode

/**
 * Quick Settings entry for manual TV pad / handheld without opening the app. State reflects the
 * effective mode when docked; undocked tiles read as inactive handheld.
 */
class DockPadSwapTileService : TileService() {
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null

    override fun onCreate() {
        super.onCreate()
        val thread = HandlerThread("DockPadSwapTile").also { it.start() }
        workerThread = thread
        worker = Handler(thread.looper)
    }

    override fun onDestroy() {
        workerThread?.quitSafely()
        workerThread = null
        worker = null
        super.onDestroy()
    }

    override fun onStartListening() {
        refreshTileAsync()
    }

    override fun onClick() {
        unlockAndRun {
            startForegroundService(
                InputMirrorSupervisorIntents.supervisorIntent(this, InputMirrorSupervisorIntents.ACTION_TOGGLE_MODE),
            )
            worker?.postDelayed({ refreshTileAsync() }, 250L)
        }
    }

    private fun refreshTileAsync() {
        val handler = worker ?: run {
            applySnapshot(computeSnapshot())
            return
        }
        handler.post {
            val snapshot = computeSnapshot()
            Handler(mainLooper).post { applySnapshot(snapshot) }
        }
    }

    private data class Snapshot(val mode: PadMode)

    private fun computeSnapshot(): Snapshot {
        val graph = InputMirrorGraph.of(applicationContext, forceDockMode = BuildConfig.FORCE_DOCK_MODE_FOR_DEV)
        val settings = graph.settingsRepository.getSettings()
        val docked = graph.dockStateRepository.isDockActive()
        val devices = if (docked) {
            runCatching { graph.inputDeviceRepository.getConnectedControllers() }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val local = devices.firstOrNull { it.isInternal }
        val padPresent = local != null &&
            devices.selectExternalController(
                local,
                settings.manualExternalGuid,
                settings.manualExternalName,
                settings.favoriteExternalId,
                settings.manualExternalId,
            ) != null
        val (forceTv, forceHandheld) = ModeController.manualForceFlags(settings.manualModeOverride)
        val mode = ModeController.desiredMode(
            displayConnected = docked,
            preferredPadPresent = padPresent,
            manualForceTvPad = forceTv,
            manualForceHandheld = forceHandheld,
            autoEnabled = settings.autoMirrorEnabled,
        )
        return Snapshot(mode)
    }

    private fun applySnapshot(snapshot: Snapshot) {
        qsTile?.apply {
            label = getString(R.string.qs_tile_label)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = when (snapshot.mode) {
                    PadMode.TvPad -> getString(R.string.mode_tv_pad)
                    PadMode.Handheld -> getString(R.string.mode_handheld)
                    PadMode.Pending -> getString(R.string.mode_pending)
                }
            }
            state = when (snapshot.mode) {
                PadMode.TvPad, PadMode.Pending -> Tile.STATE_ACTIVE
                PadMode.Handheld -> Tile.STATE_INACTIVE
            }
            updateTile()
        }
    }
}
