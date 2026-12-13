package com.odininputmirror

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
    override fun onStartListening() {
        refreshTile()
    }

    override fun onClick() {
        unlockAndRun {
            startForegroundService(
                InputMirrorSupervisorIntents.supervisorIntent(this, InputMirrorSupervisorIntents.ACTION_TOGGLE_MODE),
            )
            refreshTile()
        }
    }

    private fun refreshTile() {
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
        qsTile?.apply {
            label = getString(R.string.qs_tile_label)
            subtitle = when (mode) {
                PadMode.TvPad -> getString(R.string.mode_tv_pad)
                PadMode.Handheld -> getString(R.string.mode_handheld)
                PadMode.Pending -> getString(R.string.mode_pending)
            }
            state = when (mode) {
                PadMode.TvPad -> Tile.STATE_ACTIVE
                PadMode.Pending -> Tile.STATE_ACTIVE
                PadMode.Handheld -> Tile.STATE_INACTIVE
            }
            updateTile()
        }
    }
}