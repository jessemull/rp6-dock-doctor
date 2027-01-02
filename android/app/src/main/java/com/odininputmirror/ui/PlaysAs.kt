package com.odininputmirror.ui

import com.odininputmirror.data.AppLog
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.ui.profile.PadMatch

/**
 * The device Android has Player [player]'s presses from while docked: the built-in pad for Player 1 and
 * the daemon's own "Dock Pad N" for the others. The Retroid's own buttons come from the built-in pad too,
 * and cannot be told apart from Player 1's. Null when it cannot be told. BLOCKS on a privileged read.
 */
internal fun playsAs(
    player: Int,
    graph: InputMirrorGraph,
): PadMatch? {
    if (player > 1) return dockPadMatch(player)
    val devices = graph.inputDeviceRepository
    val target = graph.runtimeRepository.getRuntime().target
    val device = target?.let { devices.inKnownRead { devices.frameworkDevice(it) } }
    if (device == null) {
        AppLog.w(TAG, "Player 1's device was not found; no other controller can move around its mapping screen")
        return null
    }
    return PadMatch(device.name, device.vendorId, device.productId, device.descriptor)
}

/** As `multi_pad.c` names and numbers them. */
internal fun dockPadMatch(player: Int) = PadMatch("Dock Pad $player", DOCK_PAD_VENDOR, player + 1)

private const val TAG = "PlaysAs"
private const val DOCK_PAD_VENDOR = 0x2323
