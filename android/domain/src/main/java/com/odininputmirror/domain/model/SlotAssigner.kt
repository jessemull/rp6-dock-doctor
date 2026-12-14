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

    /**
     * Virtual pads this app creates via uinput (`multi_pad.c`: vendor `0x2323`, name `Dock Pad N`).
     * [guid] encodes product then vendor as 16 hex digits each, so vendor `0x2323` is the suffix.
     */
    private fun ControllerDevice.isOwnVirtualDockPad(): Boolean =
        name.startsWith("Dock Pad", ignoreCase = true) ||
            guid.endsWith("0000000000002323")
}
