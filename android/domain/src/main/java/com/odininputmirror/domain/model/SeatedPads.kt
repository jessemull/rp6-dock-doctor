package com.odininputmirror.domain.model

/**
 * The connected controllers by the player each is: the ones in the Controllers slots, and, while
 * Controller 1 is left empty, the pad picked for it. With every slot empty, the others get the
 * numbers the daemon gives them.
 */
fun seatedPads(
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
