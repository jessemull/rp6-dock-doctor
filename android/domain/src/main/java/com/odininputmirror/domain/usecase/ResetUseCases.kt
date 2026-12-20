package com.odininputmirror.domain.usecase

import com.odininputmirror.domain.model.PrivilegedError
import com.odininputmirror.domain.model.PrivilegedResult
import com.odininputmirror.domain.repository.MirrorRuntimeRepository
import com.odininputmirror.domain.repository.MirrorSettingsRepository
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Daemon start, stop and heal, the Bluetooth allowlist write, Restore stock and Reset all take this,
 * so a supervisor tick and a reset never interleave.
 */
class DaemonLock {
    private val lock = ReentrantLock()

    /**
     * Bumped by every Reset and Restore stock. A supervisor tick that read settings before either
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
 * Undo every system change. Turns the master switch off first, or the supervisor would start
 * forwarding and reapply extras on its next docked tick. Other settings are kept. BLOCKS on
 * privileged calls, Bluetooth for up to ten seconds.
 */
class RestoreStockUseCase(
    private val lock: DaemonLock,
    private val settings: MirrorSettingsRepository,
    private val restore: RestoreStock,
    private val log: (String) -> Unit = {},
) {
    operator fun invoke(): RestoreStock.Report =
        lock.withLock {
            settings.setMasterEnabled(false)
            lock.markReset()
            restore.run().also { report ->
                report.steps.forEach { step ->
                    log("${if (step.ok) "OK" else "FAIL"} ${step.name}: ${step.detail}")
                }
            }
        }
}

/**
 * Restore stock, then return settings, controller slots, mappings, and the Bluetooth pad list to
 * defaults. Setup stays done, so the wizard does not reopen on the next launch, and forwarding
 * stays off until the user turns it on: the default is on, and a docked handheld would start
 * forwarding on the next tick. BLOCKS on privileged calls.
 *
 * Fails before anything is cleared when a system change could not be undone: clearing would,
 * for one, turn the extras toggle off while the extra is still applied.
 */
class ResetProductUseCase(
    private val lock: DaemonLock,
    private val restoreStock: RestoreStockUseCase,
    private val settings: MirrorSettingsRepository,
    private val runtime: MirrorRuntimeRepository,
    private val forgetLearned: () -> Unit,
) {
    operator fun invoke(): PrivilegedResult<Unit> =
        lock.withLock {
            val report = restoreStock()
            report.unavailable?.let { return@withLock PrivilegedResult.Failed(PrivilegedError.ServiceUnavailable(it)) }
            report.firstResetBlocker?.let {
                return@withLock PrivilegedResult.Failed(
                    PrivilegedError.ResetBlocked(it.name),
                )
            }
            settings.resetToDefaults()
            settings.setMasterEnabled(false)
            runtime.clear()
            settings.setSetupCompleted(true)
            forgetLearned()
            lock.markReset()
            PrivilegedResult.Ok(Unit)
        }
}
