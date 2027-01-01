package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DaemonHandshake
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.SupervisorView

/**
 * Everything [Supervisor] reads from or does to the device. Every call BLOCKS and may throw; the
 * supervisor decides which failures end a tick.
 */
interface SupervisorEnvironment {
    fun settings(): MirrorSettings

    fun isSchemaSupported(): Boolean

    fun isDocked(): Boolean

    fun listControllers(): List<ControllerDevice>

    /** What was last launched, its controllers in the seats the running daemon reports. */
    fun runtime(): MirrorRuntimeState

    fun isMirrorRunning(): Boolean

    fun daemonHandshake(): DaemonHandshake?

    fun appliedConfigGeneration(): Long?

    fun isRunningBinaryCurrent(): Boolean

    /**
     * The binding table for the device behind [sourcePath], empty when none applies, and each Dock
     * Pad's, by player number, for the pads in [extras]. Slow: it reads the input devices, once for all.
     */
    fun tablesFor(
        devices: List<ControllerDevice>,
        sourcePath: String?,
        extras: List<ExtraPadSlot>,
    ): Pair<ControllerMapping, Map<Int, ControllerMapping>>

    /**
     * Hand the running daemon its options and tables. With [moveTo] it also moves its controllers to
     * those seats, in the same step, and they are recorded. False when it could not be told.
     */
    fun applyLiveSettings(
        settings: MirrorSettings,
        mapping: ControllerMapping,
        extraMappings: Map<Int, ControllerMapping> = emptyMap(),
        moveTo: MirrorSeats? = null,
    ): Boolean

    /**
     * Start Dock Pads for [joined] in the running daemon and record [all] as its slots. False when
     * the daemon could not be told, and the caller restarts it instead.
     */
    fun addExtraPads(
        joined: List<ExtraPadSlot>,
        all: List<ExtraPadSlot>,
    ): Boolean

    /** Throws when the launch was not delivered. */
    fun startMirror(request: MirrorStartRequest)

    fun stopMirror()

    fun healOrphanedHideNodes()

    /** Bumped by every reset; read at the start of a tick. */
    fun resetGeneration(): Long

    /** Daemon start, stop and heal, the Bluetooth allowlist write, and a reset never interleave. */
    fun <T> withDaemonLock(block: () -> T): T

    fun rememberBondedPads(stableIds: List<String>)

    fun finishPendingBluetoothEnable()

    /** [inUseStableIds] are the pads being forwarded, which a Bluetooth restart must not cut off. */
    fun reconnectBondedPads(inUseStableIds: List<String>)

    /** [restartingOff] when restarting Bluetooth is turned off: an earlier failure is no longer news. */
    fun endDockSession(restartingOff: Boolean)

    /** Auto-Close and the dock notice; see [DockSessionStart] for what each start runs. */
    fun onDockSessionStarted(
        reason: DockSessionStart,
        settings: MirrorSettings,
    )

    fun onDockSessionEnded(
        reason: DockSessionEnd,
        settings: MirrorSettings,
    )

    /**
     * Opens the app a dock or undock closed, or null when none is waiting. Run once forwarding has
     * caught up with that dock or undock.
     */
    val pendingReopen: (() -> Unit)?

    /** The per-dock switch as last kept, so a restarted process resumes the dock it was on. */
    var savedSessionChoice: DockController?

    /**
     * Apply and restore extras so they match [settings] in a session, and restore all of them outside
     * one. Called every tick, after forwarding: each change takes the privileged service a moment.
     * Nothing more is applied once [superseded], by a Turn Off or a Reset that restores them itself.
     */
    fun reconcileExtras(
        sessionActive: Boolean,
        settings: MirrorSettings,
        nowMs: Long,
        superseded: () -> Boolean,
    )

    /** Publish what the screen shows. [devices] is empty when this tick did not enumerate. */
    fun publish(
        docked: Boolean,
        devices: List<ControllerDevice>,
        mirrorRunning: Boolean,
        supervisor: SupervisorView,
    )

    /** What this tick saw, for the log. [enumerated] is false when [devices] means "did not look". */
    fun observed(
        docked: Boolean,
        devices: List<ControllerDevice>,
        enumerated: Boolean,
    )

    fun showState(state: SupervisorState)

    fun announce(notice: MirrorStartAnnouncer.Notice)

    fun announceNoPad()

    /** Names controllers as they join and drop. */
    val padNotices: PadNotices

    /** Called only when the decision changed since the last one. */
    fun logDecision(decision: String)

    fun log(message: String)

    fun warn(
        message: String,
        error: Throwable? = null,
    )
}

/** What naming controllers needs of the device. */
interface PadNotices {
    /** Who plays this dock among [devices], by the names the user knows them by. */
    fun players(
        settings: MirrorSettings,
        devices: List<ControllerDevice>,
        playerOne: ControllerDevice?,
        startedExtraPads: List<ExtraPadSlot>,
    ): List<PadPlayer>

    fun announce(notices: List<PadAnnouncer.Notice>)
}
