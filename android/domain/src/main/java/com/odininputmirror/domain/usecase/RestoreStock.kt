package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.PrivilegedServiceStatus

/**
 * Undo everything this app changed on the system, working only from what it saved: stop the
 * daemon, put hidden controller nodes back, write back dock extras, and finish an interrupted
 * Bluetooth bounce. App settings are left alone; that is Reset's job.
 *
 * Every step runs even after an earlier one fails, so one stuck step does not leave the rest
 * applied. Only a missing privileged service stops it early, because no step can work without it.
 */
class RestoreStock(
    private val serviceStatus: () -> PrivilegedServiceStatus,
    private val stopDaemon: () -> Boolean,
    private val healHiddenNodes: () -> Boolean,
    private val restoreExtras: () -> ExtrasOutcome,
    private val finishBluetooth: () -> BluetoothOutcome,
    private val warn: (String, Throwable) -> Unit = { _, _ -> },
) {
    sealed interface ExtrasOutcome {
        data object NothingSaved : ExtrasOutcome

        data object Restored : ExtrasOutcome

        data class Remaining(
            val extraIds: Set<String>,
        ) : ExtrasOutcome

        data object NoDevicePack : ExtrasOutcome
    }

    enum class BluetoothOutcome { NothingPending, Enabled, StillOff }

    /** [blocksReset] is false for a failure Reset may clear settings past. */
    data class Step(
        val name: String,
        val ok: Boolean,
        val detail: String,
        val blocksReset: Boolean = !ok,
    )

    /** [unavailable] is set when the privileged service stopped it before any step ran. */
    data class Report(
        val steps: List<Step>,
        val unavailable: PrivilegedServiceStatus? = null,
    ) {
        val ok: Boolean get() = steps.all { it.ok }
        val firstResetBlocker: Step? get() = steps.firstOrNull { it.blocksReset }
    }

    fun run(): Report {
        val status = serviceStatus()
        if (status != PrivilegedServiceStatus.Available) {
            return Report(listOf(Step("Privileged service", ok = false, detail = NO_SERVICE_DETAIL)), status)
        }
        val steps = mutableListOf<Step>()
        steps +=
            attempt("Stop forwarding", stopDaemon) { stopped ->
                if (stopped) {
                    Step("Stop forwarding", ok = true, detail = "No forwarding process is running.")
                } else {
                    Step("Stop forwarding", ok = false, detail = "A forwarding process is still running.")
                }
            }
        steps +=
            attempt("Hidden controllers", healHiddenNodes) { healed ->
                if (healed) {
                    Step("Hidden controllers", ok = true, detail = "Every hidden controller node is back.")
                } else {
                    Step("Hidden controllers", ok = false, detail = "Some controller nodes are still hidden.")
                }
            }
        steps +=
            attempt("Dock extras", restoreExtras) { outcome ->
                when (outcome) {
                    ExtrasOutcome.NothingSaved ->
                        Step("Dock extras", ok = true, detail = "No dock extras were applied.")
                    ExtrasOutcome.Restored ->
                        Step("Dock extras", ok = true, detail = "Dock extras were written back and verified.")
                    is ExtrasOutcome.Remaining ->
                        Step(
                            "Dock extras",
                            ok = false,
                            detail = "Could not restore: ${outcome.extraIds.sorted().joinToString(", ")}.",
                        )
                    // An unsupported device has nowhere to write the saved values; Reset must not be
                    // blocked forever by them.
                    ExtrasOutcome.NoDevicePack ->
                        Step(
                            "Dock extras",
                            ok = false,
                            detail = "Saved extras remain, but this device has no pack to write them back with.",
                            blocksReset = false,
                        )
                }
            }
        steps +=
            attempt("Bluetooth", finishBluetooth) { outcome ->
                when (outcome) {
                    BluetoothOutcome.NothingPending ->
                        Step("Bluetooth", ok = true, detail = "Nothing to finish.")
                    BluetoothOutcome.Enabled ->
                        Step("Bluetooth", ok = true, detail = "Turned Bluetooth back on after an interrupted bounce.")
                    BluetoothOutcome.StillOff ->
                        Step(
                            "Bluetooth",
                            ok = false,
                            detail = "Bluetooth is still off. Turn it on in quick settings.",
                            blocksReset = false,
                        )
                }
            }
        return Report(steps)
    }

    private fun <T> attempt(
        name: String,
        action: () -> T,
        describe: (T) -> Step,
    ): Step =
        runCatching(action).fold(
            onSuccess = describe,
            onFailure = { failure ->
                warn("Restore stock step failed: $name", failure)
                Step(name, ok = false, detail = FAILED_DETAIL)
            },
        )

    companion object {
        private const val NO_SERVICE_DETAIL = "The privileged service is unavailable, so nothing could be undone."
        private const val FAILED_DETAIL = "This step failed. Try again; the app log has the details."
    }
}
