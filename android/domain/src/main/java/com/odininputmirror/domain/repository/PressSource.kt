package com.odininputmirror.domain.repository

import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead

/**
 * Where the setup screen's presses come from: the running daemon's capture log while docked, or the
 * pad as Android delivers it while undocked. Either way presses arrive as the same capture results,
 * in the codes of the node the daemon reads, so a profile made one way works the other.
 */
interface PressSource {
    /**
     * Open a capture step on the running daemon.
     *
     * The app cannot listen for these events itself: the mirror holds an exclusive grab on the
     * controller and has unlinked its /dev/input node, so nothing it does reaches the framework.
     * While a step is open the daemon forwards nothing, so pressing A to map it does not also press
     * A in whatever is on screen. [player] 2–4 captures that Dock Pad's controller instead of
     * Player 1's. Returns whether the request was delivered.
     */
    fun beginCapture(
        kind: CaptureKind,
        player: Int = 1,
    ): Boolean

    /**
     * Close capture and resume forwarding. The daemon does this on its own 30 seconds after the last
     * command, so a crashed wizard cannot leave the controller mute — but say so explicitly when the
     * wizard finishes or is cancelled.
     */
    fun endCapture(player: Int = 1): Boolean

    /**
     * Ask the running daemon to echo every event it forwards into the capture log, for the live test
     * view. Expires 30 seconds after the last call, so call it again to keep it alive. [player] 2–4
     * echoes what that Dock Pad receives.
     */
    fun beginMonitor(player: Int = 1): Boolean = false

    fun endMonitor(player: Int = 1): Boolean = false

    /** Read whatever the daemon has appended to the capture log past [offset]. */
    fun readCaptures(offset: Long): CaptureRead

    /** Drop anything left in the capture log, so a new wizard run starts from a clean slate. */
    fun clearCaptures()
}
