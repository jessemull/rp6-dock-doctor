package com.odininputmirror.domain.model

/** Whether the firmware's privileged service can run commands for this app, and if not, why. */
enum class PrivilegedServiceStatus {
    Available,

    // Not registered at all: a custom ROM, or a device that never shipped it.
    Absent,

    // Registered, but the firmware refuses this app.
    AccessDenied,

    // Registered, but nothing answers behind it.
    Unresponsive,
}

/** Why a privileged operation did not happen. The UI turns each one into its own words. */
sealed interface PrivilegedError {
    data class ServiceUnavailable(
        val status: PrivilegedServiceStatus,
    ) : PrivilegedError

    /** A system change in [step] could not be undone, so nothing after it ran. */
    data class ResetBlocked(
        val step: RestoreStep,
    ) : PrivilegedError

    /** The service took the call but the command never arrived. */
    data object NotDelivered : PrivilegedError

    /** Anything else. [cause] is for the log, never for the screen. */
    data class Unexpected(
        val cause: Throwable,
    ) : PrivilegedError
}

sealed interface PrivilegedResult<out T> {
    data class Ok<T>(
        val value: T,
    ) : PrivilegedResult<T>

    data class Failed(
        val error: PrivilegedError,
    ) : PrivilegedResult<Nothing>
}
