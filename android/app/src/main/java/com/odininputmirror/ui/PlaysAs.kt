package com.odininputmirror.ui

import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.ui.profile.PadMatch

/**
 * The device Android has Player [player]'s presses from while docked: the built-in pad for Player 1 and
 * the daemon's own "Dock Pad N" for the others. Null when it cannot be told. BLOCKS on a privileged read.
 */
internal fun playsAs(
    player: Int,
    graph: InputMirrorGraph,
): PadMatch? {
    if (player > 1) return dockPadMatch(player)
    val target = graph.runtimeRepository.getRuntime().target ?: return null
    val devices = graph.inputDeviceRepository
    return devices
        .inKnownRead { devices.frameworkDevice(target) }
        ?.let { PadMatch(it.name, it.vendorId, it.productId, it.descriptor) }
}

/** As `multi_pad.c` names and numbers them. */
internal fun dockPadMatch(player: Int) = PadMatch("Dock Pad $player", DOCK_PAD_VENDOR, player + 1)

private const val DOCK_PAD_VENDOR = 0x2323
