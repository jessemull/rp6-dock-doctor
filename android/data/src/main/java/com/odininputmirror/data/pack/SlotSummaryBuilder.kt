package com.odininputmirror.data.pack

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.SlotAssigner
import com.odininputmirror.domain.model.sameStableId
import com.odininputmirror.domain.model.selectPlayerOne

/** Slot labels derived from [SlotAssigner] so UI and the daemon agree on P1–P4. */
fun buildSlotSummary(
    devices: List<ControllerDevice>,
    settings: MirrorSettings,
    // The extras the running daemon was launched with, so a pad keeps the slot it already has.
    startedExtraPads: List<ExtraPadSlot> = emptyList(),
): List<String> {
    val local = devices.firstOrNull { it.isInternal }
    if (local == null) {
        return listOf("P1: waiting for built-in controller") + (2..4).map { "P$it: —" }
    }
    val playerOne =
        devices.selectPlayerOne(
            local,
            controllerSlotIds = settings.controllerSlotIds,
            manualGuid = settings.manualExternalGuid,
            manualName = settings.manualExternalName,
            favoriteId = settings.favoriteExternalId,
            manualId = settings.manualExternalId,
        )
    if (playerOne == null) {
        val waiting = settings.favoriteExternalName?.let { "P1: waiting for $it" } ?: "P1: waiting for controller"
        return listOf(waiting) +
            (2..4).map { slot ->
                val id = ControllerSlots.normalize(settings.controllerSlotIds).getOrNull(slot - 1)
                if (!id.isNullOrBlank()) "P$slot: (Away)" else "P$slot: —"
            }
    }
    val assignment =
        SlotAssigner.assign(
            devices = devices,
            local = local,
            playerOne = playerOne,
            controllerSlotIds = settings.controllerSlotIds,
            previousExtras = startedExtraPads,
        )
    val bySlot = assignment.extraPads.associateBy { it.slot }
    val lines = mutableListOf("P1: ${playerOne.name}")
    (2..4).forEach { slot ->
        val pad = bySlot[slot]
        val name =
            pad?.let { extra ->
                devices.firstOrNull { sameStableId(it.stableId, extra.sourceStableId) }?.name
                    ?: devices.firstOrNull { it.path == extra.source }?.name
                    ?: extra.source
            }
        lines += if (name != null) "P$slot: $name" else "P$slot: (Empty)"
    }
    return lines
}
