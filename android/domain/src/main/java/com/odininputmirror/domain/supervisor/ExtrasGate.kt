package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.model.MirrorSettings
import java.util.concurrent.CancellationException

/**
 * Changes the extras at the end of a tick, so that forwarding in that tick never waits for them. With
 * many to change it can take seconds, and the next tick waits for it.
 */
internal class ExtrasGate(
    private val env: SupervisorEnvironment,
) {
    /** What the tick read, once it got as far as the dock session; null before that. */
    var settings: MirrorSettings? = null

    fun afterTick(
        sessionActive: Boolean,
        nowMs: Long,
        superseded: () -> Boolean,
    ) {
        if (superseded()) return
        val read = settings ?: return
        try {
            env.reconcileExtras(sessionActive, read, nowMs, superseded)
        } catch (failure: Exception) {
            if (failure is CancellationException || failure is InterruptedException) throw failure
            env.warn("Could not update the extras", failure)
        }
    }
}
