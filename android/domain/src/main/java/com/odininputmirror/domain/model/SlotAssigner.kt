package com.odininputmirror.domain.model

/**
 * Maps connected externals to stable player slots: P1 is chosen elsewhere (mirror onto the built-in
 * pad); P2–P4 become virtual "Dock Pad N" devices.
 *
 * When [controllerSlotIds] has any non-empty entry, extras are a **hard allowlist**: only slots 1–3
 * (players 2–4) in list order, and only when that pad is connected. Unlisted pads are ignored as
 * extras. Player 1 is chosen separately: an assigned Controller 1 is required, or an empty
 * Controller 1 auto-picks a pad that is not reserved for those extras.
 *
 * When every slot is empty, extras use discovery order with sticky [previousExtras] so a
 * mid-session disconnect does not renumber remaining pads.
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
        controllerSlotIds: List<String> = emptyList(),
        previousExtras: List<ExtraPadSlot> = emptyList(),
    ): Assignment {
        val others = eligibleExtras(devices, local, playerOne)

        if (ControllerSlots.isConfigured(controllerSlotIds)) {
            return Assignment(
                playerOne = playerOne,
                extraPads = allowlistedExtras(others, ControllerSlots.normalize(controllerSlotIds)),
            )
        }

        // Pre-setup / empty slots: soft discovery.
        return softAssign(others, previousExtras, playerOne)
    }

    /**
     * Players 2–4 while Controller 1 is assigned but absent: the same hard allowlist, with no
     * Player 1 to keep apart. Empty unless slots are configured.
     */
    fun assignWithoutPlayerOne(
        devices: List<ControllerDevice>,
        local: ControllerDevice,
        controllerSlotIds: List<String>,
    ): List<ExtraPadSlot> {
        if (!ControllerSlots.isConfigured(controllerSlotIds)) return emptyList()
        val others =
            devices.filter { device ->
                !device.isInternal &&
                    device.path != local.path &&
                    !device.isSamePhysicalControllerAs(local) &&
                    !device.stableId.isNullOrBlank() &&
                    !device.name.contains("Virtual Mouse", ignoreCase = true) &&
                    !device.isOwnVirtualDockPad()
            }
        return allowlistedExtras(others, ControllerSlots.normalize(controllerSlotIds))
    }

    private fun softAssign(
        others: List<ControllerDevice>,
        previousExtras: List<ExtraPadSlot>,
        playerOne: ControllerDevice,
    ): Assignment {
        val ordered = others.sortedBy { it.controllerNumber }
        val previousByStableId =
            previousExtras
                .mapNotNull { slot -> slot.sourceStableId?.let { it to slot } }
                .toMap()
        val usedSlots = mutableSetOf<Int>()
        val assigned = mutableListOf<ExtraPadSlot>()

        for (device in ordered) {
            val slot = previousByStableId[device.stableId]?.slot ?: continue
            if (slot !in 2..4 || !usedSlots.add(slot)) continue
            assigned.add(device.toExtraPadSlot(slot))
        }

        val remaining =
            ordered
                .filter { device -> assigned.none { it.sourceStableId == device.stableId } }
                .toMutableList()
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

    private fun allowlistedExtras(
        others: List<ControllerDevice>,
        slots: List<String>,
    ): List<ExtraPadSlot> {
        val assigned = mutableListOf<ExtraPadSlot>()
        for (player in 2..4) {
            val id = slots[player - 1]
            if (id.isBlank()) continue
            val device = others.firstOrNull { it.isFavorite(id) } ?: continue
            assigned.add(device.toExtraPadSlot(player))
        }
        return assigned
    }

    private fun eligibleExtras(
        devices: List<ControllerDevice>,
        local: ControllerDevice,
        playerOne: ControllerDevice,
    ): List<ControllerDevice> {
        val playerOneStableId = playerOne.stableId
        return devices.filter { device ->
            !device.isInternal &&
                device.path != local.path &&
                device.path != playerOne.path &&
                !device.isSamePhysicalControllerAs(local) &&
                !device.isSamePhysicalControllerAs(playerOne) &&
                !(playerOneStableId != null && device.stableId == playerOneStableId) &&
                !device.stableId.isNullOrBlank() &&
                !device.name.contains("Virtual Mouse", ignoreCase = true) &&
                !device.isOwnVirtualDockPad()
        }
    }

    private fun ControllerDevice.toExtraPadSlot(slot: Int) =
        ExtraPadSlot(
            slot = slot,
            source = path,
            sourceGuid = guid,
            sourceStableId = stableId,
            hideNodes = listOfNotNull(hideNodePath),
        )
}
