package com.odininputmirror.data.pack

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.MirrorSettings

/** Best-effort slot labels until the P2–P4 uinput daemon lands. */
fun buildSlotSummary(
    devices: List<ControllerDevice>,
    settings: MirrorSettings,
): List<String> {
    val externals = devices.filter { !it.isInternal && it.path.isNotBlank() }
    val ordered = if (settings.padPriorityIds.isEmpty()) {
        externals
    } else {
        val byId = externals.filter { it.stableId != null }.associateBy { it.stableId!! }
        settings.padPriorityIds.mapNotNull { byId[it] } +
            externals.filter { it.stableId !in settings.padPriorityIds }
    }
    val lines = mutableListOf<String>()
    lines += "P1: ${ordered.firstOrNull()?.name ?: "waiting for pad"}"
    (2..4).forEach { slot ->
        val pad = ordered.getOrNull(slot - 1)
        lines += if (pad != null) "P$slot: ${pad.name}" else "P$slot: (virtual Dock Pad $slot when wired)"
    }
    return lines
}