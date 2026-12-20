package com.odininputmirror.ui

import com.odininputmirror.domain.model.PrivilegedError
import com.odininputmirror.domain.model.PrivilegedServiceStatus

// Every failure the screen shows is worded here. Exception text is for the log: it names files,
// commands and binder internals, and it changes with the firmware.

internal fun PrivilegedServiceStatus.userMessage(): String =
    when (this) {
        PrivilegedServiceStatus.Available -> "The privileged service is working."
        PrivilegedServiceStatus.Absent ->
            "This firmware does not include the PServer service RP6 Dock Doctor needs. Custom ROMs " +
                "remove it; stock Retroid firmware has it."
        PrivilegedServiceStatus.AccessDenied ->
            "The PServer service is on this device, but the firmware refused RP6 Dock Doctor access. A " +
                "firmware update may have locked it down. Check the compatibility list before updating further."
        PrivilegedServiceStatus.Unresponsive ->
            "The PServer service is on this device but is not answering. Reboot the handheld and try again."
    }

internal fun PrivilegedError.userMessage(): String =
    when (this) {
        is PrivilegedError.ServiceUnavailable -> status.userMessage()
        is PrivilegedError.ResetBlocked ->
            "$step could not be undone, so settings were not reset. Forwarding is off. Try again."
        PrivilegedError.NotDelivered -> "The privileged service did not take the command. Try again."
        is PrivilegedError.Unexpected -> "Something went wrong. Try again; the app log has the details."
    }

/** A failure whose [message] was written for the user, not taken from an exception. */
internal class UserFacingException(
    message: String,
) : Exception(message)
