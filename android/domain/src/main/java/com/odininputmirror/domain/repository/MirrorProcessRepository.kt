package com.odininputmirror.domain.repository

import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DaemonHandshake
import com.odininputmirror.domain.model.DaemonSeats
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest

interface MirrorProcessRepository : PressSource {
    /**
     * Launch the mirror daemon. Throws when the privileged backend could not even deliver the
     * launch command (so callers can surface/back off a failed start); a delivered launch that
     * then dies is detected later via [isRunning].
     */
    fun start(request: MirrorStartRequest)

    /** Stop the mirror daemon. Throws when the backend could not deliver the stop command. */
    fun stop()

    fun isRunning(): Boolean

    /**
     * Whether the daemon binary a running mirror was launched from is the one this build ships.
     * False after an app update that changed the daemon, while the previous version's daemon is still
     * the one running. Defaults to true for backends that cannot tell.
     */
    fun isRunningBinaryCurrent(): Boolean = true

    /**
     * The running daemon's protocol and capabilities, or null when there is no fresh heartbeat to
     * read them from (not running, or still starting).
     */
    fun daemonHandshake(): DaemonHandshake? = null

    fun clearProcessFiles()

    /**
     * Restore any /dev/input node a crashed or killed daemon left hidden (unlinked but never
     * restored). A cheap no-op when there is nothing to heal; call it when the mirror is not running
     * so a lingering hidden node can't keep the external controller invisible.
     */
    fun healOrphanedHideNodes()

    /**
     * Hand the live options to a running daemon without restarting it — which matters because a
     * restart has to release the exclusive grab, leaving the controller visible to the whole system
     * for about a second. Returns whether the request was delivered; the daemon confirms that it
     * actually adopted them through [appliedConfigGeneration].
     */
    fun applyLiveSettings(
        settings: MirrorSettings,
        mapping: ControllerMapping,
        extraMappings: Map<Int, ControllerMapping> = emptyMap(),
    ): Boolean

    /** Ask the running daemon to start Dock Pads for [pads]; false when it could not be told. */
    fun addExtraPads(pads: List<ExtraPadSlot>): Boolean = false

    /**
     * Move the running daemon's controllers to [seats] and hand it [settings] with the tables that go
     * with them, in one step. False when it could not be told; [daemonSeats] confirms it was done.
     */
    fun arrange(
        seats: MirrorSeats,
        settings: MirrorSettings,
        mapping: ControllerMapping,
        extraMappings: Map<Int, ControllerMapping>,
    ): Boolean = false

    /** Who plays which seat of the running daemon, or null when there is no fresh heartbeat to tell. */
    fun daemonSeats(): DaemonSeats? = null

    /**
     * Generation of the config the running daemon has adopted, or null when it cannot be read — no
     * fresh heartbeat, or a daemon that has not echoed a generation yet. Callers leave a running
     * mirror alone on null; a generation that differs from settings is what requests a live apply.
     */
    fun appliedConfigGeneration(): Long?
}
