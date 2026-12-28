package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.BaselineProblem
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.model.RestoreDetail
import com.odininputmirror.domain.model.RestoreStep

/**
 * Undo everything this app changed on the system, working only from what it saved: stop the
 * daemon, put hidden controller nodes back, write back dock extras, and finish an interrupted
 * Bluetooth bounce. App settings are left alone; that is Reset's job.
 *
 * Every step runs even after an earlier one fails, so one stuck step does not leave the rest
 * applied. Only a missing privileged service stops it early, because no step can work without it.
 */
class UndoSystemChanges(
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

        /** [names] are the extras' on-screen names, or their ids when the pack no longer has them. */
        data class Remaining(
            val names: Set<String>,
        ) : ExtrasOutcome

        /** The saved values could not be loaded; [problem] says why. */
        data class NotLoaded(
            val problem: BaselineProblem,
        ) : ExtrasOutcome
    }

    enum class BluetoothOutcome { NothingPending, Enabled, StillOff }

    /** [blocksReset] is false for a failure Reset may clear settings past. */
    data class Step(
        val name: RestoreStep,
        val ok: Boolean,
        val detail: RestoreDetail,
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
            return Report(
                listOf(Step(RestoreStep.PrivilegedService, ok = false, detail = RestoreDetail.NoService)),
                status,
            )
        }
        val steps = mutableListOf<Step>()
        steps +=
            attempt(RestoreStep.StopForwarding, stopDaemon) { stopped ->
                val detail =
                    if (stopped) RestoreDetail.NoForwardingProcess else RestoreDetail.ForwardingStillRunning
                Step(RestoreStep.StopForwarding, stopped, detail)
            }
        steps +=
            attempt(RestoreStep.HiddenControllers, healHiddenNodes) { healed ->
                val detail = if (healed) RestoreDetail.ControllersBack else RestoreDetail.ControllersStillHidden
                Step(RestoreStep.HiddenControllers, healed, detail)
            }
        steps +=
            attempt(RestoreStep.DockExtras, restoreExtras) { outcome ->
                val step = RestoreStep.DockExtras
                when (outcome) {
                    ExtrasOutcome.NothingSaved -> Step(step, ok = true, detail = RestoreDetail.NoExtrasApplied)
                    ExtrasOutcome.Restored -> Step(step, ok = true, detail = RestoreDetail.ExtrasRestored)
                    is ExtrasOutcome.Remaining ->
                        Step(step, ok = false, detail = RestoreDetail.ExtrasRemaining(outcome.names.sorted()))
                    // Trying again cannot load them, so Reset must not be blocked forever by them.
                    is ExtrasOutcome.NotLoaded ->
                        Step(
                            step,
                            ok = false,
                            detail = RestoreDetail.ExtrasNotLoaded(outcome.problem),
                            blocksReset = false,
                        )
                }
            }
        steps +=
            attempt(RestoreStep.Bluetooth, finishBluetooth) { outcome ->
                val step = RestoreStep.Bluetooth
                when (outcome) {
                    BluetoothOutcome.NothingPending ->
                        Step(step, ok = true, detail = RestoreDetail.BluetoothNothingPending)
                    BluetoothOutcome.Enabled -> Step(step, ok = true, detail = RestoreDetail.BluetoothEnabled)
                    BluetoothOutcome.StillOff ->
                        Step(step, ok = false, detail = RestoreDetail.BluetoothStillOff, blocksReset = false)
                }
            }
        return Report(steps)
    }

    private fun <T> attempt(
        name: RestoreStep,
        action: () -> T,
        describe: (T) -> Step,
    ): Step =
        runCatching(action).fold(
            onSuccess = describe,
            onFailure = { failure ->
                warn("Undo step failed: $name", failure)
                Step(name, ok = false, detail = RestoreDetail.StepFailed)
            },
        )
}
