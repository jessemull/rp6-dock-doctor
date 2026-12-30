package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.PrivilegedError
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.repository.MirrorRuntimeRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Daemon start, stop and heal, the Bluetooth allowlist write, Turn Off and Reset all take this,
 * so a supervisor tick and a reset never interleave.
 */
class DaemonLock {
    private val lock = ReentrantLock()

    /**
     * Bumped by every Reset and Turn Off. A supervisor tick that read settings before either
     * must not start the daemon or rewrite the allowlist from what it read.
     */
    @Volatile
    var resetGeneration = 0L
        private set

    fun <T> withLock(block: () -> T): T = lock.withLock(block)

    /** Call with the lock held. */
    fun markReset() {
        check(lock.isHeldByCurrentThread) { "markReset without the daemon lock" }
        resetGeneration += 1
    }
}

/**
 * Turn RP6 Dock Doctor off and undo every system change. The master switch goes off first, or the
 * supervisor would start forwarding and reapply extras on its next docked tick. Other settings are
 * kept, and nothing is force-stopped. BLOCKS on privileged calls, Bluetooth for up to ten seconds.
 */
class TurnOffUseCase(
    private val lock: DaemonLock,
    private val settings: MirrorSettingsRepository,
    private val restore: UndoSystemChanges,
    private val log: (String) -> Unit = {},
    /** Drops the per-dock controller switch, which ends with the dock session. */
    private val forgetSessionChoice: () -> Unit = {},
) {
    operator fun invoke(): UndoSystemChanges.Report =
        lock.withLock {
            // A switch that cannot be saved still turns this run off, so undo everything, then say so.
            val saved = runCatching { settings.setMasterEnabled(false) }
            forgetSessionChoice()
            lock.markReset()
            val report = restore.run()
            report.steps.forEach { step ->
                log("${if (step.ok) "OK" else "FAIL"} ${step.name}: ${step.detail}")
            }
            saved.exceptionOrNull()?.let { log("FAIL saving the switch: ${it.message}") }
            // Steps that failed say more than the save does, and throwing would drop them.
            if (report.ok) saved.getOrThrow()
            report
        }
}

/**
 * Turn off, then return settings, controller slots, mappings, and the Bluetooth pad list to
 * defaults. Setup stays done, so the wizard does not reopen on the next launch, and forwarding
 * stays off until the user turns it on: the default is on, and a docked handheld would start
 * forwarding on the next tick. BLOCKS on privileged calls.
 *
 * Fails before anything is cleared when a system change could not be undone: clearing would,
 * for one, turn the extras toggle off while the extra is still applied.
 */
class ResetProductUseCase(
    private val lock: DaemonLock,
    private val turnOff: TurnOffUseCase,
    private val settings: MirrorSettingsRepository,
    private val runtime: MirrorRuntimeRepository,
    private val forgetLearned: () -> Unit,
) {
    operator fun invoke(): PrivilegedResult<Unit> =
        lock.withLock {
            val report = turnOff()
            report.unavailable?.let { return@withLock PrivilegedResult.Failed(PrivilegedError.ServiceUnavailable(it)) }
            report.firstResetBlocker?.let {
                return@withLock PrivilegedResult.Failed(
                    PrivilegedError.ResetBlocked(it.name),
                )
            }
            settings.resetToDefaults()
            // The reset has already stored it off, so finish the reset before reporting this.
            val saved = runCatching { settings.setMasterEnabled(false) }
            runtime.clear()
            settings.setSetupCompleted(true)
            forgetLearned()
            lock.markReset()
            saved.getOrThrow()
            PrivilegedResult.Ok(Unit)
        }
}
