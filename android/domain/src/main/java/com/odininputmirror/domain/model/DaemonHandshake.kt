package com.odininputmirror.domain.model

/** What a running daemon reported about itself in its heartbeat. */
data class DaemonHandshake(
    /** False for a daemon of another protocol, including one from before the handshake. */
    val compatible: Boolean,
    val supportsRumble: Boolean,
)
