package com.odininputmirror.ui

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerSlots
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.SlotAssigner
import com.odininputmirror.domain.model.isFavorite
import com.odininputmirror.domain.supervisor.PadPlayer

/** A connected controller and the player it is. */
data class DockPlayer(
    val player: Int,
    val name: String,
)

/**
 * The connected controllers by the player each is, as [seatedPads] has them. Each is shown as
 * [padLabels] has it among every connected pad.
 */
internal fun dockPlayers(
    slotIds: List<String>,
    devices: List<ControllerDevice>,
    playerOne: ControllerDevice?,
    startedExtras: List<ExtraPadSlot> = emptyList(),
    ownNames: Map<String, String> = emptyMap(),
): List<DockPlayer> =
    seatedPads(slotIds, devices, playerOne, startedExtras)
        .named(devices, ownNames)
        .map { (player, _, name) -> DockPlayer(player, name) }

/** [dockPlayers] for the supervisor's notices, which tell controllers apart by id. */
internal fun padPlayers(
    slotIds: List<String>,
    devices: List<ControllerDevice>,
    playerOne: ControllerDevice?,
    startedExtras: List<ExtraPadSlot>,
    ownNames: Map<String, String>,
): List<PadPlayer> =
    seatedPads(slotIds, devices, playerOne, startedExtras)
        .named(devices, ownNames)
        .mapNotNull { (player, pad, name) -> pad.stableId?.let { PadPlayer(it, player, name) } }

private fun List<Pair<Int, ControllerDevice>>.named(
    devices: List<ControllerDevice>,
    ownNames: Map<String, String>,
): List<Triple<Int, ControllerDevice, String>> {
    val labels =
        padLabels(
            (devices.filterNot { it.isInternal } + map { it.second }).mapNotNull { pad ->
                pad.stableId?.let { it to pad.name }
            },
            ownNames,
        )
    return map { (player, pad) -> Triple(player, pad, labels[pad.stableId] ?: pad.name) }
}

/**
 * The connected controllers by the player each is: the ones in the Controllers slots, and, while
 * Controller 1 is left empty, the pad picked for it. With every slot empty, the others get the
 * numbers the daemon gives them.
 */
private fun seatedPads(
    slotIds: List<String>,
    devices: List<ControllerDevice>,
    playerOne: ControllerDevice?,
    startedExtras: List<ExtraPadSlot>,
): List<Pair<Int, ControllerDevice>> {
    val externals = devices.filterNot { it.isInternal }
    val slots = ControllerSlots.normalize(slotIds)
    val found =
        slots
            .mapIndexedNotNull { index, id ->
                if (id.isBlank()) return@mapIndexedNotNull null
                externals.firstOrNull { it.isFavorite(id) }?.let { index + 1 to it }
            }.toMutableList()
    val picked = playerOne?.takeIf { slots[0].isBlank() && it.path.isNotBlank() && !it.isInternal }
    if (picked != null && found.none { it.second.path == picked.path }) found.add(0, 1 to picked)
    val local = devices.firstOrNull { it.isInternal }
    if (!ControllerSlots.isConfigured(slots) && picked != null && local != null) {
        SlotAssigner
            .assign(devices, local, picked, previousExtras = startedExtras)
            .extraPads
            .forEach { extra ->
                externals.firstOrNull { it.path == extra.source }?.let { found.add(extra.slot to it) }
            }
    }
    return found
}
