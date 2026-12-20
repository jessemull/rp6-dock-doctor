package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.model.DaemonHandshake

/**
 * Decides what to do about a running daemon that speaks another protocol.
 *
 * The first mismatch is almost always a daemon left running across an app update — often one from
 * before the handshake, which writes no protocol line at all — so it gets one relaunch of the
 * bundled binary. If the daemon we launched ourselves still disagrees, the bundled binary is the
 * problem, and relaunching it again would only flash the pad visible every few seconds: the guard
 * holds for the rest of the process, which an app update (the only fix) restarts anyway.
 */
internal class DaemonProtocolGuard {
    enum class Verdict { Compatible, Relaunch, Hold }

    private var relaunched = false
    private var holding = false

    val isHolding: Boolean get() = holding

    /** [handshake] is null while there is nothing to read yet; that changes nothing. */
    fun observe(handshake: DaemonHandshake?): Verdict {
        if (holding) return Verdict.Hold
        return when {
            handshake == null -> Verdict.Compatible
            handshake.compatible -> {
                relaunched = false
                Verdict.Compatible
            }
            // Asked again every tick until the relaunch actually happens: a throttled restart is not one.
            !relaunched -> Verdict.Relaunch
            else -> {
                holding = true
                Verdict.Hold
            }
        }
    }

    /** The bundled binary was launched in answer to [Verdict.Relaunch]. */
    fun onRelaunched() {
        relaunched = true
    }
}
