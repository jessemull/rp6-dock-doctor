package com.odininputmirror.data.pack

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.SlotAssigner
import com.odininputmirror.domain.model.selectExternalController

/** Slot labels derived from [SlotAssigner] so UI and the daemon agree on P1–P4. */
fun buildSlotSummary(
    devices: List<ControllerDevice>,
    settings: MirrorSettings,
): List<String> {
    val local = devices.firstOrNull { it.isInternal }
    if (local == null) {
        return listOf("P1: waiting for built-in pad") + (2..4).map { "P$it: —" }
    }
    val playerOne = devices.selectExternalController(
        local,
        settings.manualExternalGuid,
        settings.manualExternalName,
        settings.favoriteExternalId,
        settings.manualExternalId,
    )
    if (playerOne == null) {
        return listOf("P1: waiting for pad") + (2..4).map { "P$it: —" }
    }
    val assignment = SlotAssigner.assign(
        devices = devices,
        local = local,
        playerOne = playerOne,
        padPriorityIds = settings.padPriorityIds,
        previousExtras = settings.startedExtraPads,
    )
    val bySlot = assignment.extraPads.associateBy { it.slot }
    val lines = mutableListOf("P1: ${playerOne.name}")
    (2..4).forEach { slot ->
        val pad = bySlot[slot]
        val name = pad?.let { extra ->
            devices.firstOrNull { it.path == extra.source || it.stableId == extra.sourceStableId }?.name
                ?: extra.source
        }
        lines += if (name != null) "P$slot: $name" else "P$slot: (empty)"
    }
    return lines
}
