package com.odininputmirror.domain.supervisor

/**
 * Decides what to do when the running daemon has not adopted the options the user saved.
 *
 * A push is a config write plus a "reload" on the control fifo, and the fifo reports delivery, not
 * adoption: a daemon that cannot parse the document keeps its old options and simply never echoes
 * the new generation. Pushing again every tick did nothing but repeat that, forever, with the toggle
 * on screen showing a value the pad was not using.
 *
 * So each generation gets [maxPushes] pushes, then one restart — a fresh daemon also receives the
 * options as command-line flags, which it falls back to when the config file is unusable, so the
 * user's change still lands. If even that daemon does not echo the generation, the watch holds: more
 * restarts would release the grab and flash the pad visible on every round, for a change that a
 * restart has already delivered as best it can. A newer generation starts the count over.
 *
 * The daemon says what it adopted only with its next heartbeat, a second apart, so a tick woken sooner
 * than [ackMs] after a push waits for that instead of counting against the daemon.
 */
internal class LiveSettingsWatch(
    private val maxPushes: Int = 3,
    private val ackMs: Long = 1_500L,
) {
    enum class Action { Push, Wait, Restart, Hold }

    private var generation: Long? = null
    private var pushes = 0
    private var restarted = false
    private var pushedAtMs = 0L

    /** What to do at [nowMs] about a daemon that has not yet adopted [target]. */
    fun next(
        target: Long,
        nowMs: Long,
    ): Action {
        if (target != generation) {
            generation = target
            pushes = 0
            restarted = false
        }
        if (pushes > 0 && !restarted && nowMs - pushedAtMs < ackMs) return Action.Wait
        if (pushes < maxPushes) {
            pushes++
            pushedAtMs = nowMs
            return Action.Push
        }
        if (!restarted) {
            restarted = true
            return Action.Restart
        }
        return Action.Hold
    }
}
