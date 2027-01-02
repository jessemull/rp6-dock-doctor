package com.odininputmirror.ui

import com.odininputmirror.data.PadBattery
import com.odininputmirror.data.ofPad
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.seatedPads
import com.odininputmirror.domain.supervisor.PadPlayer

/** A connected controller and the player it is. */
data class DockPlayer(
    val player: Int,
    val name: String,
    /** Null until it has been asked. One that cannot be asked, such as a wired one, has no level at once. */
    val battery: PadBattery? = null,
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
    batteries: Map<String, PadBattery> = emptyMap(),
): List<DockPlayer> =
    seatedPads(slotIds, devices, playerOne, startedExtras)
        .named(devices, ownNames)
        .map { (player, pad, name) -> DockPlayer(player, name, batteries.ofPad(pad.stableId)) }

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
