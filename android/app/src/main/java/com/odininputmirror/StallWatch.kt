package com.odininputmirror

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.supervisor.SupervisorWatchdog
import kotlinx.coroutines.delay

/**
 * Checks every [SupervisorWatchdog.CHECK_MS] that the supervisor's tick is still returning, for as
 * long as [isSupervising] says there is one, and reports a stall once and its end once.
 */
internal suspend fun watchForStalls(
    isSupervising: () -> Boolean,
    uptimeMs: () -> Long,
    tickStartedAtMs: () -> Long,
    onStalled: (seconds: Long) -> Unit,
    onResumed: () -> Unit,
) {
    val stalls = SupervisorWatchdog()
    while (true) {
        delay(SupervisorWatchdog.CHECK_MS)
        if (!isSupervising()) return
        when (val event = stalls.check(uptimeMs(), tickStartedAtMs())) {
            is SupervisorWatchdog.Event.Stalled -> {
                AppLog.w("InputMirrorSupervisor", "Supervisor tick has not finished for ${event.seconds}s")
                onStalled(event.seconds)
            }
            SupervisorWatchdog.Event.Resumed -> {
                AppLog.i("InputMirrorSupervisor", "Supervisor ticks resumed")
                onResumed()
            }
            null -> Unit
        }
    }
}
