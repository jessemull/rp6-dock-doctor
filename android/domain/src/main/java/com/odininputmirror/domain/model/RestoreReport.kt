package com.odininputmirror.domain.model

// What Turn Off reports, as data: the app words it from its string resources.

/** One system change Turn Off undoes, or the service they all need. */
enum class RestoreStep { PrivilegedService, StopForwarding, HiddenControllers, DockExtras, Bluetooth }

/** How a [RestoreStep] went. */
sealed interface RestoreDetail {
    data object NoService : RestoreDetail

    data object NoForwardingProcess : RestoreDetail

    data object ForwardingStillRunning : RestoreDetail

    data object ControllersBack : RestoreDetail

    data object ControllersStillHidden : RestoreDetail

    data object NoExtrasApplied : RestoreDetail

    data object ExtrasRestored : RestoreDetail

    /** [names] are the extras' on-screen names, or their ids when the pack no longer has them. */
    data class ExtrasRemaining(
        val names: List<String>,
    ) : RestoreDetail

    data class ExtrasNotLoaded(
        val problem: BaselineProblem,
    ) : RestoreDetail

    data object BluetoothNothingPending : RestoreDetail

    data object BluetoothEnabled : RestoreDetail

    data object BluetoothStillOff : RestoreDetail

    /** The step threw; the log has why. */
    data object StepFailed : RestoreDetail
}

/** Why the saved extra values could not be loaded. */
sealed interface BaselineProblem {
    data class NewerVersion(
        val version: Int,
    ) : BaselineProblem

    /** [keptAs] is the name the unreadable file was moved to, null when it could not be moved. */
    data class Unreadable(
        val keptAs: String?,
    ) : BaselineProblem
}
