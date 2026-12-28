package com.odininputmirror.domain.supervisor

/**
 * Whether launched daemons stay up. PServer reports only that a launch command was delivered, so a
 * daemon that exits at once looks like a successful start until a later tick finds it gone.
 *
 * One such death is expected now and then (a pad republishes and takes its node with it) and is left
 * to the quick retry. [deathsBeforeFailure] in a row is a failed start, and stays one until a
 * launched daemon has been seen running [confirmMs] after its launch.
 */
internal class LaunchWatch(
    private val confirmMs: Long,
    private val deathsBeforeFailure: Int = 2,
) {
    private var launchedAt: Long? = null
    private var deaths = 0

    val failing: Boolean get() = deaths >= deathsBeforeFailure

    fun onLaunch(now: Long) {
        launchedAt = now
    }

    /** Called every tick, before the tick acts. */
    fun observe(
        now: Long,
        mirrorRunning: Boolean,
    ) {
        val at = launchedAt ?: return
        if (!mirrorRunning) {
            deaths++
            launchedAt = null
        } else if (now - at >= confirmMs) {
            deaths = 0
            launchedAt = null
        }
    }

    /** The daemon is being stopped on purpose: its going away says nothing about the launch. */
    fun onStop() {
        launchedAt = null
    }

    /** Nothing is meant to be running: the next start is judged afresh. */
    fun reset() {
        launchedAt = null
        deaths = 0
    }
}
