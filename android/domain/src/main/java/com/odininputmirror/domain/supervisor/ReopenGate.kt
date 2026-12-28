package com.odininputmirror.domain.supervisor

/**
 * Holds an app closed at a dock or undock until the controllers it should find are in place, so it
 * does not start on the old set.
 */
internal class ReopenGate(
    private val env: SupervisorEnvironment,
) {
    // When the app is opened again even if forwarding has not caught up.
    var deadlineMs = 0L

    /** Set by a tick that found forwarding where this dock state leaves it. */
    var forwardingSettled = false

    /** Open the waiting app if it is time, and return how long the supervisor may sleep. */
    fun afterTick(
        nowMs: Long,
        sleepMs: Long,
    ): Long {
        val reopen = env.pendingReopen ?: return sleepMs
        if (!forwardingSettled && nowMs < deadlineMs) return minOf(sleepMs, deadlineMs - nowMs)
        runCatching { reopen() }.onFailure { env.warn("Could not reopen the closed app", it) }
        return sleepMs
    }
}
