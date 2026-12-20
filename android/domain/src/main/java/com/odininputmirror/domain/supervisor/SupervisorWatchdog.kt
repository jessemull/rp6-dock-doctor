package com.odininputmirror.domain.supervisor

/**
 * Notices a tick that never finished. Every privileged command is bounded, but a binder call into a
 * wedged service is not, and a tick stuck there would leave the notification claiming all is well.
 */
class SupervisorWatchdog(
    private val stallMs: Long = STALL_MS,
) {
    sealed interface Event {
        data class Stalled(
            val seconds: Long,
        ) : Event

        data object Resumed : Event
    }

    private var stallReported = false

    /** Called every [CHECK_MS]. Reports a stall once, and its end once. */
    fun check(
        nowMs: Long,
        tickStartedAtMs: Long,
    ): Event? {
        val stalledMs = nowMs - tickStartedAtMs
        return when {
            stalledMs > stallMs && !stallReported -> {
                stallReported = true
                Event.Stalled(stalledMs / 1000)
            }
            stalledMs <= stallMs && stallReported -> {
                stallReported = false
                Event.Resumed
            }
            else -> null
        }
    }

    companion object {
        const val CHECK_MS = 30_000L

        // The longest healthy gap is a 15 s sleep plus a tick of a few bounded commands.
        const val STALL_MS = 120_000L
    }
}
