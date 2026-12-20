package com.odininputmirror

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.mode.ModeController
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.selectPlayerOne

/**
 * Quick Settings entry for manual TV pad / handheld without opening the app. State reflects the
 * effective mode when docked; undocked tiles read as inactive handheld. The master switch off
 * leaves the tile inactive and ignores taps.
 */
class Rp6DockDoctorTileService : TileService() {
    // Last successful docked listing. A failed read keeps this instead of pretending no pads are connected.
    private var lastDevices: List<ControllerDevice> = emptyList()
    private var hasListedDevices = false

    @Volatile
    private var toggleEnabled = true
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null

    override fun onCreate() {
        super.onCreate()
        val thread = HandlerThread("Rp6DockDoctorTile").also { it.start() }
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
        if (!toggleEnabled) return
        unlockAndRun {
            startSupervisor(
                TAG,
                InputMirrorSupervisorIntents.supervisorIntent(this, InputMirrorSupervisorIntents.ACTION_TOGGLE_MODE),
            )
            worker?.postDelayed({ refreshTileAsync() }, 250L)
        }
    }

    private fun refreshTileAsync() {
        val handler = worker ?: return
        handler.post {
            val snapshot = computeSnapshot()
            Handler(mainLooper).post { applySnapshot(snapshot) }
        }
    }

    private data class Snapshot(
        val mode: PadMode,
        val masterOff: Boolean = false,
        val listingFailed: Boolean = false,
    ) {
        val allowsToggle: Boolean get() = !masterOff && !listingFailed
    }

    private fun computeSnapshot(): Snapshot {
        val graph = appGraph
        val settings = graph.settingsRepository.getSettings()
        if (!settings.masterEnabled) {
            return Snapshot(mode = PadMode.Handheld, masterOff = true)
        }
        val docked = graph.dockStateRepository.isDockActive()
        val devices =
            if (!docked) {
                emptyList()
            } else {
                runCatching { graph.inputDeviceRepository.getConnectedControllers() }
                    .onFailure { AppLog.w(TAG, "Could not list controllers", it) }
                    .fold(
                        onSuccess = { listed ->
                            lastDevices = listed
                            hasListedDevices = true
                            listed
                        },
                        onFailure = {
                            if (hasListedDevices) {
                                lastDevices
                            } else {
                                return Snapshot(
                                    mode = PadMode.Pending,
                                    listingFailed = true,
                                )
                            }
                        },
                    )
            }
        val local = devices.firstOrNull { it.isInternal }
        val padPresent =
            local != null &&
                devices.selectPlayerOne(
                    local,
                    controllerSlotIds = settings.controllerSlotIds,
                    manualGuid = settings.manualExternalGuid,
                    manualName = settings.manualExternalName,
                    favoriteId = settings.favoriteExternalId,
                    manualId = settings.manualExternalId,
                ) != null
        val (forceTv, forceHandheld) = ModeController.manualForceFlags(settings.manualModeOverride)
        val mode =
            ModeController.desiredMode(
                displayConnected = docked,
                preferredPadPresent = padPresent,
                manualForceTvPad = forceTv,
                manualForceHandheld = forceHandheld,
                autoEnabled = settings.autoMirrorEnabled,
            )
        return Snapshot(mode)
    }

    private fun applySnapshot(snapshot: Snapshot) {
        toggleEnabled = snapshot.allowsToggle
        qsTile?.apply {
            label = getString(R.string.qs_tile_label)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle =
                    when {
                        snapshot.listingFailed -> getString(R.string.tile_controllers_unreadable)
                        snapshot.masterOff -> getString(R.string.tile_master_off)
                        snapshot.mode == PadMode.TvPad -> getString(R.string.mode_tv_pad)
                        snapshot.mode == PadMode.Handheld -> getString(R.string.mode_handheld)
                        else -> getString(R.string.mode_pending)
                    }
            }
            state =
                when {
                    snapshot.listingFailed -> Tile.STATE_UNAVAILABLE
                    snapshot.masterOff || snapshot.mode == PadMode.Handheld -> Tile.STATE_INACTIVE
                    else -> Tile.STATE_ACTIVE
                }
            updateTile()
        }
    }

    private companion object {
        const val TAG = "Rp6DockDoctorTile"
    }
}
