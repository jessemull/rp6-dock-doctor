package com.odininputmirror.domain.model

/**
 * Maps connected externals to stable player slots: P1 is chosen elsewhere (mirror onto the built-in
 * pad); P2–P4 become virtual "Dock Pad N" devices in priority order after P1.
 *
 * Pads the user has ranked in [padPriorityIds] are re-slotted in that order, including ones that
 * already have a slot, so a Settings reorder takes effect. Pads with no priority entry keep their
 * slot across reconnects and mid-session disconnects so a non-last extra leaving does not renumber
 * the remaining pads (and force a mirror restart).
 */
object SlotAssigner {
    data class Assignment(
        val playerOne: ControllerDevice,
        val extraPads: List<ExtraPadSlot>,
    )

    fun assign(
        devices: List<ControllerDevice>,
        local: ControllerDevice,
        playerOne: ControllerDevice,
        padPriorityIds: List<String>,
        previousExtras: List<ExtraPadSlot> = emptyList(),
    ): Assignment {
        val playerOneStableId = playerOne.stableId
        val others = devices.filter { device ->
            !device.isInternal &&
                device.path != local.path &&
                device.path != playerOne.path &&
                !device.isSamePhysicalControllerAs(local) &&
                !device.isSamePhysicalControllerAs(playerOne) &&
                // P1's raw HID node shares the twin's stableId but is a different path/number —
                // treating it as P2 restarts the mirror in a loop.
                !(playerOneStableId != null && device.stableId == playerOneStableId) &&
                // Real BT/USB pads carry a stableId. Firmware twins, virtual mice, and other
                // republished ghosts do not — and must never become Dock Pad 2–4.
                !device.stableId.isNullOrBlank() &&
                !device.name.contains("Virtual Mouse", ignoreCase = true) &&
                // Our own uinput extras (vendor 0x2323, name "Dock Pad N") must never be re-slotted.
                !device.isOwnVirtualDockPad()
        }
        val ordered = orderByPriority(padPriorityIds, others)
        val previousByStableId = previousExtras
            .mapNotNull { slot -> slot.sourceStableId?.let { it to slot } }
            .toMap()
        val held = ordered.mapNotNull { device ->
            val stableId = device.stableId ?: return@mapNotNull null
            val prior = previousByStableId[stableId] ?: return@mapNotNull null
            if (prior.slot !in 2..4) return@mapNotNull null
            device to prior.slot
        }
        // Ranked pads give up sticky slots and take those slots again in priority order.
        val (ranked, pinned) = held.partition { (device, _) ->
            padPriorityIds.any { id -> device.isFavorite(id) }
        }
        val usedSlots = mutableSetOf<Int>()
        val assigned = mutableListOf<ExtraPadSlot>()

        for ((device, slot) in pinned) {
            if (slot in usedSlots) continue
            assigned.add(device.toExtraPadSlot(slot))
            usedSlots.add(slot)
        }

        val rankSlots = ranked.map { it.second }.distinct().filter { it !in usedSlots }.sorted()
        val rankDevices = ordered.filter { device ->
            ranked.any { (heldDevice, _) -> heldDevice.stableId == device.stableId }
        }
        for ((device, slot) in rankDevices.zip(rankSlots)) {
            assigned.add(device.toExtraPadSlot(slot))
            usedSlots.add(slot)
        }

        // Fill empty slots 2–4 with remaining pads (priority order), capped at three extras.
        val remaining = ordered.filter { device ->
            assigned.none { it.sourceStableId != null && it.sourceStableId == device.stableId }
        }.toMutableList()
        for (slot in 2..4) {
            if (slot in usedSlots) continue
            val device = remaining.removeFirstOrNull() ?: break
            assigned.add(device.toExtraPadSlot(slot))
            usedSlots.add(slot)
        }

        return Assignment(
            playerOne = playerOne,
            extraPads = assigned.sortedBy { it.slot },
        )
    }

    private fun ControllerDevice.toExtraPadSlot(slot: Int) = ExtraPadSlot(
        slot = slot,
        source = path,
        sourceGuid = guid,
        sourceStableId = stableId,
        hideNodes = listOfNotNull(hideNodePath),
    )

    private fun orderByPriority(padPriorityIds: List<String>, devices: List<ControllerDevice>): List<ControllerDevice> {
        if (padPriorityIds.isEmpty()) {
            return devices.sortedBy { it.controllerNumber }
        }
        val remaining = devices.toMutableList()
        val ordered = mutableListOf<ControllerDevice>()
        for (id in padPriorityIds) {
            val index = remaining.indexOfFirst { it.isFavorite(id) }
            if (index >= 0) {
                ordered.add(remaining.removeAt(index))
            }
        }
        ordered.addAll(remaining.sortedBy { it.controllerNumber })
        return ordered
    }

    private fun ControllerDevice.isSamePhysicalControllerAs(other: ControllerDevice): Boolean =
        controllerNumber > 0 && controllerNumber == other.controllerNumber
}
