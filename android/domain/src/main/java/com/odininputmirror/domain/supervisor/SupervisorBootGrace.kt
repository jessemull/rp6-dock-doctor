package com.odininputmirror.domain.supervisor

/** Boot quiet period before auto-mirror Start/Restart runs (see [Supervisor]). */
object SupervisorBootGrace {
    const val MS = 20_000L

    fun inGracePeriod(elapsedRealtimeMs: Long): Boolean = elapsedRealtimeMs < MS
}
