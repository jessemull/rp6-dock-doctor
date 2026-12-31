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

    /** The binding table for the device behind [sourcePath]; empty when none applies. */
    fun mappingFor(
        devices: List<ControllerDevice>,
        sourcePath: String?,
    ): ControllerMapping

    /** Each Dock Pad's table, by player number, for the pads in [extras]. */
    fun extraMappingsFor(
        devices: List<ControllerDevice>,
        extras: List<ExtraPadSlot>,
    ): Map<Int, ControllerMapping> = emptyMap()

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

    /** Extras, Auto-Close and the dock notice; see [DockSessionStart] for what each start runs. */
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

    /** Put back extras left applied while no session is active; called every tick. */
    fun reconcileExtras(
        sessionActive: Boolean,
        nowMs: Long,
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

    /** Called only when the decision changed since the last one. */
    fun logDecision(decision: String)

    fun log(message: String)

    fun warn(
        message: String,
        error: Throwable? = null,
    )
}
