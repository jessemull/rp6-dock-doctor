package com.odininputmirror.ui

import android.content.Context
import com.odininputmirror.R
import com.odininputmirror.domain.model.PrivilegedError
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.label

// Wording for privileged-service failures. Exception text is for the log, never for the screen: it
// names files, commands and binder internals, and it changes with the firmware.

internal fun PrivilegedServiceStatus.userMessage(context: Context): String =
    context.getString(
        when (this) {
            PrivilegedServiceStatus.Available -> R.string.privileged_service_available
            PrivilegedServiceStatus.Absent -> R.string.privileged_service_absent
            PrivilegedServiceStatus.AccessDenied -> R.string.privileged_service_access_denied
            PrivilegedServiceStatus.Unresponsive -> R.string.privileged_service_unresponsive
        },
    )

internal fun PrivilegedError.userMessage(context: Context): String =
    when (this) {
        is PrivilegedError.ServiceUnavailable -> status.userMessage(context)
        is PrivilegedError.ResetBlocked ->
            context.getString(
                R.string.privileged_error_reset_blocked,
                step.label(context),
            )
        PrivilegedError.NotDelivered -> context.getString(R.string.privileged_error_not_delivered)
        is PrivilegedError.Unexpected -> context.getString(R.string.privileged_error_unexpected)
    }

/** A failure whose [message] was written for the user, not taken from an exception. */
internal class UserFacingException(
    message: String,
) : Exception(message)
