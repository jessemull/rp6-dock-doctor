package com.odininputmirror

/** Boot quiet period before auto-mirror Start/Restart runs (see [InputMirrorSupervisorService]). */
object SupervisorBootGrace {
    const val MS = 20_000L

    fun inGracePeriod(elapsedRealtimeMs: Long): Boolean = elapsedRealtimeMs < MS
}