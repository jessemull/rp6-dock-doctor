package com.odininputmirror

import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import com.odininputmirror.data.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Wakes the supervisor when the system reports a dock or a controller, instead of leaving it to the
 * next poll. Main thread only.
 */
internal class SystemWakeListeners(
    private val scope: CoroutineScope,
    /** Whether a dock is showing now; may throw. */
    private val isDockActive: () -> Boolean,
    private val onDockReading: (Boolean) -> Unit,
    /** How long a connect (true) or disconnect (false) has to last before it counts. */
    private val displaySettleMs: suspend (Boolean) -> Long,
    /** A controller changed while it stayed connected, which its id does not show. */
    private val onDeviceChanged: () -> Unit,
    private val wake: () -> Unit,
) {
    private var deviceSettle: Job? = null
    private var displaySettle: Job? = null
    private var displayManager: DisplayManager? = null
    private var inputManager: InputManager? = null

    // Last raw dock reading a display event produced.
    private var lastDockSeen: Boolean? = null

    val displayListener =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                noteDockReading()
                wakeAfterDisplaySettles(connecting = true)
            }

            override fun onDisplayRemoved(displayId: Int) {
                noteDockReading()
                wakeAfterDisplaySettles(connecting = false)
            }

            // Changes arrive for things that are not docking at all (brightness, refresh rate), so only
            // wake when the dock verdict itself flipped. It is read from DisplayManager alone, no PServer.
            override fun onDisplayChanged(displayId: Int) {
                val before = lastDockSeen
                val docked = noteDockReading()
                if (docked == null || docked != before) wakeAfterDisplaySettles(connecting = docked == true)
            }
        }

    val inputDeviceListener =
        object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = wakeAfterDeviceSettles()

            override fun onInputDeviceRemoved(deviceId: Int) = wakeAfterDeviceSettles()

            override fun onInputDeviceChanged(deviceId: Int) {
                onDeviceChanged()
                wakeAfterDeviceSettles()
            }
        }

    // A null handler delivers on the calling thread's looper.
    fun register(
        displays: DisplayManager?,
        inputs: InputManager?,
    ) {
        displayManager =
            displays?.also { manager ->
                runCatching { manager.registerDisplayListener(displayListener, null) }
                    .onFailure { AppLog.w(TAG, "Could not listen for display changes", it) }
            }
        inputManager =
            inputs?.also { manager ->
                runCatching { manager.registerInputDeviceListener(inputDeviceListener, null) }
                    .onFailure { AppLog.w(TAG, "Could not listen for controller changes", it) }
            }
    }

    fun unregister() {
        displayManager?.let { manager ->
            runCatching { manager.unregisterDisplayListener(displayListener) }
                .onFailure { AppLog.w(TAG, "Could not stop listening for display changes", it) }
        }
        inputManager?.let { manager ->
            runCatching { manager.unregisterInputDeviceListener(inputDeviceListener) }
                .onFailure { AppLog.w(TAG, "Could not stop listening for controller changes", it) }
        }
        displayManager = null
        inputManager = null
    }

    private fun noteDockReading(): Boolean? {
        val docked =
            runCatching { isDockActive() }
                .onFailure { AppLog.w(TAG, "Could not read dock state after a display event", it) }
                .getOrNull()
        lastDockSeen = docked
        if (docked != null) onDockReading(docked)
        return docked
    }

    /**
     * Wake the supervisor once the dock has settled. The tick itself holds the old verdict until a
     * new reading has lasted; this only brings a tick round when that delay is up. Connect and
     * disconnect use separate delays from settings.
     */
    private fun wakeAfterDisplaySettles(connecting: Boolean) {
        displaySettle?.cancel()
        displaySettle =
            scope.launch {
                delay(displaySettleMs(connecting))
                wake()
            }
    }

    /**
     * Wake the supervisor once the burst of input events a connect produces has died down.
     *
     * A pad connecting is not one event: the firmware republishes it under its own vendor id and
     * deletes the original node, so the framework reports an add, another add and a remove in quick
     * succession. Deciding on the first one can launch the daemon on the node about to vanish.
     * Every event pushes the wake back to [DEVICE_SETTLE_MS] after it. A periodic tick or a display
     * or screen wake can still decide in the middle of a burst.
     */
    private fun wakeAfterDeviceSettles() {
        deviceSettle?.cancel()
        deviceSettle =
            scope.launch {
                delay(DEVICE_SETTLE_MS)
                wake()
            }
    }

    companion object {
        private const val TAG = "InputMirrorSupervisor"

        // Quiet period after the last controller event before the supervisor decides.
        // Identical BT pads (two 8BitDo N30s, etc.) connect seconds apart; a 250ms window
        // started the mirror/hide path on the first pad and broke pairing the second.
        const val DEVICE_SETTLE_MS = 4000L
    }
}
