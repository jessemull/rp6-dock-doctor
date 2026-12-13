package com.odininputmirror.domain.model

/**
 * Maps connected externals to stable player slots: P1 is chosen elsewhere (mirror onto the built-in
 * pad); P2–P4 become virtual "Dock Pad N" devices in priority order after P1.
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
    ): Assignment {
        val others = devices.filter { device ->
            !device.isInternal &&
                device.path != local.path &&
                device.path != playerOne.path &&
                !device.isSamePhysicalControllerAs(local) &&
                !device.isSamePhysicalControllerAs(playerOne) &&
                // Real BT/USB pads carry a stableId. Firmware twins, virtual mice, and other
                // republished ghosts do not — and must never become Dock Pad 2–4.
                !device.stableId.isNullOrBlank() &&
                !device.name.contains("Virtual Mouse", ignoreCase = true)
        }
        val ordered = orderByPriority(padPriorityIds, others)
        val extras = ordered.take(3).mapIndexed { index, device ->
            ExtraPadSlot(
                slot = index + 2,
                source = device.path,
                sourceGuid = device.guid,
                hideNodes = listOfNotNull(device.hideNodePath),
            )
        }
        return Assignment(playerOne = playerOne, extraPads = extras)
    }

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