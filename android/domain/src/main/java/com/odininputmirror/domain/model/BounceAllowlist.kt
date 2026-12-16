package com.odininputmirror.domain.model

/**
 * Bluetooth bounce may only target pads the user assigned. When every slot is empty the leftover
 * pre-Controllers manual pick is the remaining allowlist; a configured slot list never grows from
 * live or bonded devices.
 */
fun bounceAllowlistIds(
    controllerSlotIds: List<String>,
    manualExternalId: String?,
): List<String> =
    if (ControllerSlots.isConfigured(controllerSlotIds)) {
        ControllerSlots.normalize(controllerSlotIds).filter { it.isNotBlank() }
    } else {
        listOfNotNull(manualExternalId?.takeIf { it.isNotBlank() })
    }
