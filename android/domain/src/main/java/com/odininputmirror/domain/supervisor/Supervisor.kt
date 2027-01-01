package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.mode.ModeController
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorRuntimeState
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.SlotAssigner
import com.odininputmirror.domain.model.SupervisorView
import com.odininputmirror.domain.model.bounceAllowlistIds
import com.odininputmirror.domain.model.seats
import com.odininputmirror.domain.model.selectPlayerOne
import com.odininputmirror.domain.usecase.AutoMirrorDecision
import com.odininputmirror.domain.usecase.ResolveAutoMirrorDecisionUseCase
import com.odininputmirror.domain.usecase.heldPlayerOne
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicReference

/**
 * Keeps the dock mirror running: dock and pad changes, the master switch, and live settings.
 *
 * One [tick] reads the device, decides, acts through [SupervisorEnvironment], and says how long to
 * sleep. Ticks run one at a time; only [requestSessionChoice], [reportStall], [stopMirror] and the
 * volatile views are touched from other threads.
 */
class Supervisor(
    private val env: SupervisorEnvironment,
    private val timing: SupervisorTiming = SupervisorTiming(),
) {
    @Volatile
    var state: SupervisorState = SupervisorState.WaitingForDock
        private set

    @Volatile
    var padMode: PadMode = PadMode.Handheld
        private set

    val daemonIncompatible: Boolean get() = protocolGuard.isHolding

    /** Docked with the master on, as of the last tick. */
    @Volatile
    var inDockSession: Boolean = false
        private set

    /** The per-dock switch: set from the notification or tile, cleared when the session ends. */
    @Volatile
    var sessionChoice: DockController? = null
        private set

    /** What plays this dock, as of the last tick; null outside a session. */
    @Volatile
    var sessionController: DockController? = null
        private set

    private val requestedChoice = AtomicReference<DockController?>(null)
    private val startGate =
        MirrorStartGate(
            restartThrottleMs = timing.restartThrottleMs,
            deliveryFailureBackoffMs = timing.startRetryBackoffMs,
            maxQuickRetries = timing.maxQuickStartRetries,
        )
    private val announcer = MirrorStartAnnouncer()
    private val padAnnouncer = PadAnnouncer()
    private val launchWatch = LaunchWatch(confirmMs = timing.restartThrottleMs)
    private val liveSettingsWatch = LiveSettingsWatch()
    private val arrangeWatch = ArrangeWatch()
    private val protocolGuard = DaemonProtocolGuard()
    private val resolveDecision = ResolveAutoMirrorDecisionUseCase()
    private var heldGeneration: Long? = null

    private val dockSession = DockSessionTracker()
    private var announcedPadMode: PadMode? = null
    private var lastController: DockController? = null
    private var loggedDecision: String? = null
    private var tickResetGeneration = 0L

    // The reset count behind the last look at the dock session; null before the first.
    private var observedGeneration: Long? = null
    private val reopenGate = ReopenGate(env)
    private val extrasGate = ExtrasGate(env)
    private val extraPadWatch = ExtraPadWatch(warn = { env.warn(it) })
    private val stateLock = Any()

    /**
     * Play this dock with [choice]. Taken on the next tick when a dock session is active, dropped
     * otherwise; the user's setting itself is never changed.
     */
    fun requestSessionChoice(choice: DockController) {
        requestedChoice.set(choice)
    }

    /** A system call has not returned for too long: the notification must stop claiming all is well. */
    fun reportStall() {
        setState(SupervisorState.Error)
    }

    /** Runs one tick at [nowMs] (elapsedRealtime) and returns how long to sleep before the next. */
    fun tick(
        nowMs: Long,
        uiVisible: Boolean,
    ): Long {
        reopenGate.forwardingSettled = false
        extrasGate.settings = null
        val sleepMs =
            try {
                val sleep = runTick(nowMs, uiVisible)
                if (!resetSinceTickStarted()) env.announceLowBatteries(padAnnouncer, nowMs, announcer.isOnDue)
                padAnnouncer.nextCheckMs(nowMs)?.let { minOf(it, sleep) } ?: sleep
            } catch (failure: Exception) {
                if (failure is CancellationException || failure is InterruptedException) throw failure
                // Transient root/device failures are expected during reconnects.
                env.warn("Supervisor tick failed", failure)
                setState(SupervisorState.Error)
                timing.errorIntervalMs
            }
        // First, so that after an undock the app does not wait for the extras. On a dock with a pad it opens
        // a tick later, once forwarding has started, and so after them.
        val nextSleepMs = reopenGate.afterTick(nowMs, sleepMs)
        // A Reset or Turn Off during this tick, or during the extras, restored them itself, and settings
        // read before it must not apply them again.
        extrasGate.afterTick(dockSession.isActive, nowMs, superseded = ::resetSinceTickStarted)
        return nextSleepMs
    }

    /** Stop the daemon; a failure is logged, not thrown. Also how a hook's `mirror.stop` lands. */
    fun stopMirror(reason: String) {
        launchWatch.onStop()
        runCatching { env.withDaemonLock { env.stopMirror() } }
            .onFailure { env.warn("stopMirror failed ($reason)", it) }
    }

    private fun runTick(
        now: Long,
        uiVisible: Boolean,
    ): Long {
        // Read before the settings, so a reset that lands after this read is caught at start.
        tickResetGeneration = env.resetGeneration()
        val settings = env.settings()
        val docked = env.isDocked()
        // Enumerating is the one privileged call per tick, so it is skipped when nobody reads the
        // list: undocked with the screen hidden, where the decision ignores it anyway.
        val listed =
            if (!docked && !uiVisible) {
                null
            } else {
                runCatching { env.listControllers() }.getOrElse { error ->
                    env.warn("Could not list controllers", error)
                    // Undock must still reach the stop below; docked there is no decision without it.
                    if (docked) {
                        env.observed(docked = true, devices = emptyList(), enumerated = false)
                        throw error
                    }
                    null
                }
            }
        val allDevices = listed.orEmpty()
        val runtime = env.runtime()
        if (!env.isSchemaSupported()) {
            // Settings from a newer version mean nothing reliable to this one: no allowlist, no
            // extras, no mirror — only putting back what this app left changed, until the user resets.
            finishPendingBluetoothEnable()
            val running = env.isMirrorRunning()
            if (!running) env.healHiddenNodes()
            // The saved values have their own format, and no session is run on these settings.
            env.reconcileExtras(false, settings, now, ::resetSinceTickStarted)
            padAnnouncer.endSession()
            return standDown(now, Observation(docked, listed, running, runtime), StandDown.SettingsTooNew)
        }

        // Always, including when the list is empty, so a removed slot leaves the bounce allowlist.
        val configuredPadIds = bounceAllowlistIds(settings.controllerSlotIds, settings.manualExternalId)
        runCatching {
            env.withDaemonLock { if (!resetSinceTickStarted()) env.rememberBondedPads(configuredPadIds) }
        }.onFailure { env.warn("remember bonded pads failed", it) }
        finishPendingBluetoothEnable()
        // A switch to the Retroid's buttons not yet taken below already stops the bounces.
        if (docked &&
            settings.masterEnabled &&
            settings.bluetoothReconnect &&
            (sessionChoice ?: settings.dockController) == DockController.External &&
            requestedChoice.get() != DockController.BuiltIn
        ) {
            // Under the lock, so a Turn Off cannot finish its Bluetooth check and then be followed
            // by a bounce decided from the settings read before it.
            runCatching {
                env.withDaemonLock {
                    // Read again: the switch may have been turned off since this tick read the settings.
                    if (!resetSinceTickStarted() && env.settings().bluetoothReconnect) {
                        env.reconnectBondedPads(forwardedPadIds(allDevices, runtime))
                    }
                }
            }.onFailure { env.warn("Bluetooth reconnect failed", it) }
        } else if (!docked || !settings.masterEnabled || !settings.bluetoothReconnect) {
            // Turning the app or the reconnect off forgets the pads seen, as undocking does.
            env.endDockSession(restartingOff = !settings.bluetoothReconnect)
        }
        val mirrorRunning = env.isMirrorRunning()
        startGate.observe(now, mirrorRunning)
        // A Reset or Turn Off during this tick stopped the daemon itself.
        if (!resetSinceTickStarted()) launchWatch.observe(now, mirrorRunning)
        // A node a crashed daemon left hidden is healed while nothing runs.
        if (!mirrorRunning) env.healHiddenNodes()
        val seen = Observation(docked, listed, mirrorRunning, runtime)
        publish(seen, mirrorRunning)
        // A list read before a Reset is not remembered after it.
        env.observed(docked, allDevices, listed != null && !resetSinceTickStarted())

        // Settings read before a Reset or Turn Off must not apply extras again after it restored them;
        // the next tick reads them afresh. One that lands while a hook runs is undone by that tick.
        val edge =
            if (resetSinceTickStarted()) {
                null
            } else {
                val restarted = observedGeneration.let { it != null && it != tickResetGeneration }
                observedGeneration = tickResetGeneration
                dockSession.observe(docked, settings.masterEnabled, restarted)
            }
        var starting: DockSessionStart? = null
        when (edge) {
            is DockSessionTracker.Edge.Started -> {
                padAnnouncer.endSession()
                // Only a real dock closes apps; its pad may still be on the way.
                reopenGate.deadlineMs = now + timing.reopenWaitMs
                // A process that starts on a dock carries on with it, the switch included.
                when (edge.reason) {
                    DockSessionStart.Resumed -> sessionChoice = env.savedSessionChoice
                    // Off and on again between two ticks never reads as an end.
                    DockSessionStart.TurnedOn -> sessionChoice = null
                    DockSessionStart.Docked -> Unit
                }
                starting = edge.reason
            }
            is DockSessionTracker.Edge.Ended -> {
                sessionChoice = null
                if (padAnnouncer.endSession()) env.announce(MirrorStartAnnouncer.Notice.Off)
                // Nothing is coming: this tick stops whatever was forwarding.
                reopenGate.deadlineMs = now
                env.logged("Undock actions") { env.onDockSessionEnded(edge.reason, settings) }
            }
            null -> Unit
        }
        extrasGate.settings = settings
        if (starting == null) {
            return play(now, seen, settings)
        }
        // Auto-Close can take a second or more, and the player is waiting for the controller.
        return try {
            play(now, seen, settings)
        } finally {
            // One that lands while the controller starts has put everything back: the next tick starts over.
            if (!resetSinceTickStarted()) {
                env.logged("Dock actions") { env.onDockSessionStarted(starting, settings) }
            }
        }
    }

    /** Decides what plays now, and has it play. */
    private fun play(
        now: Long,
        seen: Observation,
        settings: MirrorSettings,
    ): Long {
        val docked = seen.docked
        val runtime = seen.runtime
        val mirrorRunning = seen.mirrorRunning
        val sessionShown = inDockSession to sessionChoice
        val controller = sessionControllerFor(settings)
        if (sessionShown != (inDockSession to sessionChoice)) publish(seen, mirrorRunning)
        if (dockSession.isActive && !resetSinceTickStarted()) {
            val held =
                seen.runtime.seats.playerOne
                    ?.takeIf { seen.mirrorRunning }
            env.announcePads(padAnnouncer, now, seen.dockDevices, held, seen.runtime, settings, controller)
        }

        if (!settings.masterEnabled) {
            padMode = desiredMode(seen, settings, controller)
            return standDown(now, seen, StandDown.MasterOff)
        }
        val switched = lastController != null && lastController != controller
        lastController = controller
        val mode = desiredMode(seen, settings, controller)
        padMode = mode
        announcePadModeIfNeeded(mode)
        // Docked on the Retroid's own controls, Players 2–4 still play.
        val builtInPlays = docked && controller == DockController.BuiltIn
        if (mode != PadMode.TvPad && !builtInPlays) return standDown(now, seen, StandDown.notTvPad(mode, docked))

        val verdict = protocolGuard.observe(if (mirrorRunning) env.daemonHandshake() else null)
        if (verdict == DaemonProtocolGuard.Verdict.Hold) {
            if (mirrorRunning || runtime.expectedRunning) {
                env.warn("The bundled daemon reports another protocol; stopping it and holding")
            }
            return standDown(now, seen, StandDown.DaemonIncompatible)
        }
        if (verdict == DaemonProtocolGuard.Verdict.Relaunch) {
            env.warn("The running daemon reports another protocol; relaunching the bundled one")
        }
        // The player changed what plays this dock: a restart that takes must not wait out the throttle.
        if (switched && mirrorRunning) startGate.reset()
        return decide(now, seen, settings, verdict, builtInPlays)
    }

    private fun decide(
        now: Long,
        seen: Observation,
        settings: MirrorSettings,
        verdict: DaemonProtocolGuard.Verdict,
        builtInPlays: Boolean,
    ): Long {
        val mirrorRunning = seen.mirrorRunning
        val runtime = seen.runtime
        val devices = seen.dockDevices
        if (!mirrorRunning) extraPadWatch.reset()
        val runningExtras = extraPadWatch.running(runtime.startedExtraPads, devices)
        val decision =
            resolveDecision(
                devices = devices,
                settings = settings,
                runtime = runtime.copy(startedExtraPads = runningExtras),
                mirrorRunning = mirrorRunning,
                restartAllowed = startGate.isLaunchAllowed(now, mirrorRunning),
                appliedGeneration = if (mirrorRunning) env.appliedConfigGeneration() else null,
                // A daemon of another protocol is the wrong code running, like one left over from an
                // update: the same once-per-occurrence restart replaces it.
                runningBinaryCurrent =
                    !mirrorRunning ||
                        (verdict == DaemonProtocolGuard.Verdict.Compatible && env.isRunningBinaryCurrent()),
                builtInPlays = builtInPlays,
            ) ?: return standDown(now, seen, if (builtInPlays) StandDown.HandheldDocked else StandDown.Pending)
        // Also true when the boot grace or a reset then holds the start.
        val startsDaemon = decision.startsDaemon
        // A start held by the boot grace is logged as that, not as a start.
        val booting = startsDaemon && SupervisorBootGrace.inGracePeriod(now)
        logDecision(if (booting) "BootGrace" else decision.toString())

        arrangeWatch.onDecision(decision)
        val acted = act(now, decision, seen, settings, verdict)
        var runningNow = mirrorRunning
        val changedWhoPlays = startsDaemon || decision is AutoMirrorDecision.Arrange
        if (changedWhoPlays || acted.stoppedForNextTick) {
            // The snapshot above predates this tick's action; publish the outcome now.
            runningNow = env.isMirrorRunning()
            publish(seen, runningNow)
        }
        // "On" waits for a later tick: a daemon that exits at once still reads as running in this one.
        if (!startsDaemon || !runningNow) announce(now, runningNow)
        // Up since before this tick, so it has had time to hide the pads it forwards.
        reopenGate.forwardingSettled = mirrorRunning && runningNow && !startsDaemon && !acted.stoppedForNextTick
        return acted.sleepMs
    }

    /** Does what [decision] says. */
    private fun act(
        now: Long,
        decision: AutoMirrorDecision,
        seen: Observation,
        settings: MirrorSettings,
        verdict: DaemonProtocolGuard.Verdict,
    ): Acted {
        val runtime = seen.runtime
        val devices = seen.dockDevices
        var stoppedForNextTick = false
        val sleepMs =
            when (decision) {
                AutoMirrorDecision.WaitingForRestartThrottle -> {
                    if (launchWatch.failing || state == SupervisorState.MirrorStartFailed) {
                        setState(SupervisorState.MirrorStartFailed)
                    } else {
                        setState(SupervisorState.Restarting)
                    }
                    timing.intervalMs
                }
                AutoMirrorDecision.Running -> {
                    setState(forwardingState())
                    timing.intervalMs
                }
                AutoMirrorDecision.ApplyLiveSettings -> {
                    stoppedForNextTick = applyLiveSettings(now, settings, devices, runtime)
                    setState(if (stoppedForNextTick) SupervisorState.Restarting else forwardingState())
                    timing.intervalMs
                }
                is AutoMirrorDecision.AddExtraPads -> {
                    // The joining pad's table goes into the config first, so its Dock Pad starts mapped.
                    stoppedForNextTick = !addJoinedPads(decision, settings, devices, runtime)
                    setState(if (stoppedForNextTick) SupervisorState.Restarting else forwardingState())
                    timing.intervalMs
                }
                is AutoMirrorDecision.Arrange -> {
                    stoppedForNextTick = !arrange(decision.seats, settings, devices)
                    setState(if (stoppedForNextTick) SupervisorState.Restarting else forwardingState())
                    timing.intervalMs
                }
                is AutoMirrorDecision.Start -> launch(now, decision.request, devices, restart = false, verdict)
                is AutoMirrorDecision.Restart -> launch(now, decision.request, devices, restart = true, verdict)
            }
        return Acted(sleepMs, stoppedForNextTick)
    }

    /** False when the daemon did not take the seats and was stopped, for a fresh start with them. */
    private fun arrange(
        seats: MirrorSeats,
        settings: MirrorSettings,
        devices: List<ControllerDevice>,
    ): Boolean {
        if (resetSinceTickStarted()) return true
        if (!arrangeWatch.mayAsk(seats)) {
            env.warn("The daemon never moved its controllers; restarting it")
            stopMirror("controllers not moved")
            return false
        }
        var deliveryError: Throwable? = null
        val sent =
            runCatching { pushConfig(settings, devices, seats.forwardedPlayerOne?.source, seats.extraPads, seats) }
                .onFailure { deliveryError = it }
                .getOrDefault(false)
        if (sent == true) extraPadWatch.onRequested(seats.extraPads)
        if (sent == false) {
            env.warn("Could not move the daemon's controllers; restarting it", deliveryError)
            stopMirror("could not move controllers")
        }
        return sent != false
    }

    /** False when the daemon could not be told and was stopped, for a fresh start with every pad. */
    private fun addJoinedPads(
        decision: AutoMirrorDecision.AddExtraPads,
        settings: MirrorSettings,
        devices: List<ControllerDevice>,
        runtime: MirrorRuntimeState,
    ): Boolean {
        var deliveryError: Throwable? = null
        val tablesSent =
            runCatching { pushConfig(settings, devices, runtime.source, decision.all) }
                .onFailure { deliveryError = it }
                .getOrDefault(false)
        // Null after a reset: nothing to add to, and nothing to record as started.
        val added =
            when (tablesSent) {
                true -> unlessReset { env.addExtraPads(decision.joined, decision.all) }
                false -> false
                null -> null
            }
        if (added == true) extraPadWatch.onRequested(decision.joined)
        if (added == false) {
            env.warn("Could not add a joining pad to the daemon; restarting it", deliveryError)
            stopMirror("could not add a joining pad")
        }
        return added != false
    }

    /**
     * Hands the running daemon its options and tables; false when they could not be delivered, null
     * when nothing was sent because of a reset since the tick started.
     */
    private fun pushConfig(
        settings: MirrorSettings,
        devices: List<ControllerDevice>,
        source: String?,
        extras: List<ExtraPadSlot>,
        moveTo: MirrorSeats? = null,
    ): Boolean? {
        val from = System.nanoTime()
        // The tables are slow privileged reads, so they are built before the lock is taken.
        val (mapping, extraMappings) = env.tablesFor(devices, source?.ifEmpty { null }, extras)
        return unlessReset { env.applyLiveSettings(settings, mapping, extraMappings, moveTo) }
            .also { env.logTime(if (moveTo == null) "Sending settings" else "Moving controllers", from) }
    }

    /** Runs [block] under the daemon lock, or not at all (null) after a reset since the tick started. */
    private fun <T> unlessReset(block: () -> T): T? =
        env.withDaemonLock { if (resetSinceTickStarted()) null else block() }

    /** True when the daemon was stopped so the next tick starts a fresh one with the new options. */
    private fun applyLiveSettings(
        now: Long,
        settings: MirrorSettings,
        devices: List<ControllerDevice>,
        runtime: MirrorRuntimeState,
    ): Boolean {
        if (resetSinceTickStarted()) return false
        return when (liveSettingsWatch.next(settings.configGeneration, now)) {
            LiveSettingsWatch.Action.Wait -> false
            LiveSettingsWatch.Action.Push -> {
                var deliveryError: Throwable? = null
                val delivered =
                    runCatching { pushConfig(settings, devices, runtime.source, runtime.startedExtraPads) }
                        .onFailure { deliveryError = it }
                        .getOrDefault(false)
                if (delivered == false) {
                    // Alive but deaf on its control channel: a restart carries the new options.
                    env.warn("Could not deliver settings to the daemon; restarting it", deliveryError)
                    stopMirror("live settings undelivered")
                }
                delivered == false
            }
            LiveSettingsWatch.Action.Restart -> {
                // Delivered but never adopted. A fresh daemon also gets the options as flags.
                env.warn("The daemon never adopted config generation ${settings.configGeneration}; restarting it")
                stopMirror("live settings rejected")
                true
            }
            LiveSettingsWatch.Action.Hold -> {
                if (heldGeneration != settings.configGeneration) {
                    heldGeneration = settings.configGeneration
                    env.warn(
                        "Config generation ${settings.configGeneration} still not adopted after a restart; no more pushes",
                    )
                }
                false
            }
        }
    }

    private fun launch(
        now: Long,
        planned: MirrorStartRequest,
        devices: List<ControllerDevice>,
        restart: Boolean,
        verdict: DaemonProtocolGuard.Verdict,
    ): Long {
        // After boot the Bluetooth stack and pads are still reconnecting; grabbing the first pad up
        // can break the second's HID connect.
        if (SupervisorBootGrace.inGracePeriod(now)) {
            setState(SupervisorState.WaitingForExternalController)
            return timing.intervalMs
        }
        val from = System.nanoTime()
        val (mapping, extraMappings) =
            env.tablesFor(devices, planned.source.ifEmpty { null }, planned.extraPads)
        val request = planned.copy(mapping = mapping, extraMappings = extraMappings)
        if (launchWatch.failing) {
            env.warn("The daemon keeps exiting right after launch; see the daemon log")
            setState(SupervisorState.MirrorStartFailed)
        } else {
            setState(if (restart) SupervisorState.Restarting else SupervisorState.Starting)
        }
        if (restart) stopMirror("restart")
        val delivered = startMirror(request)
        if (delivered == true) {
            env.logTime(if (restart) "Restarting the daemon" else "Starting the daemon", from)
            extraPadWatch.reset()
            launchWatch.onLaunch(now)
            setState(forwardingState())
            if (restart && verdict == DaemonProtocolGuard.Verdict.Relaunch) protocolGuard.onRelaunched()
        }
        if (delivered != null) {
            startGate.onLaunch(now, delivered)
            announcer.onLaunch(delivered)
        }
        return if (delivered == true) timing.postLaunchCheckMs else timing.intervalMs
    }

    /**
     * True when started, false when the start failed, null without trying when a reset landed after
     * this tick read its settings. A skipped start is not a failed launch: no backoff, no notice.
     */
    private fun startMirror(request: MirrorStartRequest): Boolean? =
        runCatching {
            env.withDaemonLock {
                if (resetSinceTickStarted()) {
                    env.log("Skipped start: RP6 Dock Doctor was reset during this tick")
                    null
                } else {
                    env.startMirror(request)
                    true
                }
            }
        }.getOrElse { failure ->
            env.warn("Mirror start failed for ${request.source} -> ${request.target}", failure)
            setState(SupervisorState.MirrorStartFailed)
            false
        }

    private fun finishPendingBluetoothEnable() {
        runCatching { env.finishPendingBluetoothEnable() }
            .onFailure { env.warn("Bluetooth pending enable failed", it) }
    }

    /** The one way a tick ends without forwarding: stop what runs, publish, maybe announce, sleep. */
    private fun standDown(
        now: Long,
        seen: Observation,
        why: StandDown,
    ): Long {
        logDecision(why.decision)
        var runningNow = seen.mirrorRunning
        if (runningNow || seen.runtime.expectedRunning) {
            stopMirror(why.stopReason)
            runningNow = env.isMirrorRunning()
        }
        publish(seen, runningNow)
        if (why.announces) announce(now, runningNow)
        // Switched off by the user: switching back on is a fresh start, not a flapping device.
        if (why.resetsStartGate) startGate.reset()
        launchWatch.reset()
        // Anything but waiting for a pad is what this dock will have.
        reopenGate.forwardingSettled = why != StandDown.Pending
        setState(why.state)
        return why.sleep(timing)
    }

    private fun publish(
        seen: Observation,
        mirrorRunning: Boolean,
    ) = env.publish(
        seen.docked,
        seen.listed,
        mirrorRunning,
        SupervisorView(
            padMode = padMode,
            daemonIncompatible = protocolGuard.isHolding,
            inDockSession = inDockSession,
            sessionChoice = sessionChoice,
            startFailed = state == SupervisorState.MirrorStartFailed,
        ),
    )

    /** Active, unless launches keep dying and this one has not proved itself yet. */
    private fun forwardingState() =
        if (launchWatch.failing) SupervisorState.MirrorStartFailed else SupervisorState.Active

    private fun announce(
        now: Long,
        mirrorRunning: Boolean,
    ) {
        if (launchWatch.failing && mirrorRunning) return
        val notice = announcer.next(mirrorRunning)
        val allowed = notice.takeIf { padAnnouncer.allows(it, mirrorRunning) }
        val overdue = MirrorStartAnnouncer.Notice.Off.takeIf { padAnnouncer.stopIsOverdue(now, mirrorRunning) }
        for (said in listOfNotNull(allowed, overdue)) {
            env.announce(said)
            padAnnouncer.onNotice(now)
        }
    }

    private fun announcePadModeIfNeeded(mode: PadMode) {
        if (mode == announcedPadMode) return
        announcedPadMode = mode
        // The one that just dropped is about to be named, or is back in a moment.
        if (mode == PadMode.Pending && !padAnnouncer.isWaiting) env.announceNoPad()
    }

    /**
     * Takes a pending per-dock switch and returns what plays this dock. A switch back to the setting,
     * or a setting changed to match the switch, leaves no switch behind.
     */
    private fun sessionControllerFor(settings: MirrorSettings): DockController {
        val requested = requestedChoice.getAndSet(null)
        val active = dockSession.isActive
        if (active && requested != null) sessionChoice = requested
        if (sessionChoice == settings.dockController) sessionChoice = null
        val controller = sessionChoice ?: settings.dockController
        // Outside a session there is none, so undock and turn off both clear the kept one.
        if (!resetSinceTickStarted()) env.savedSessionChoice = sessionChoice
        inDockSession = active
        sessionController = if (active) controller else null
        return controller
    }

    private fun desiredMode(
        seen: Observation,
        settings: MirrorSettings,
        controller: DockController,
    ): PadMode =
        ModeController.desiredMode(
            displayConnected = seen.docked,
            preferredPadPresent = preferredPadPresent(seen.dockDevices, settings),
            controller = controller,
        )

    private fun logDecision(decision: String) {
        if (decision == loggedDecision) return
        loggedDecision = decision
        env.logDecision(decision)
    }

    // Locked: the stall watchdog reports from its own thread while a tick may still finish.
    private fun setState(next: SupervisorState) {
        synchronized(stateLock) {
            if (state == next) return
            state = next
            env.showState(next)
        }
    }

    private fun resetSinceTickStarted() = env.resetGeneration() != tickResetGeneration

    private class Observation(
        val docked: Boolean,
        /** Null when this tick did not look. */
        val listed: List<ControllerDevice>?,
        val mirrorRunning: Boolean,
        val runtime: MirrorRuntimeState,
    ) {
        val dockDevices: List<ControllerDevice> get() = if (docked) listed.orEmpty() else emptyList()
    }

    /**
     * What carrying out a decision came to. [stoppedForNextTick] is true when the daemon was stopped and
     * left for a later tick to start; a restart starts it again itself, so there it is false.
     */
    private class Acted(
        val sleepMs: Long,
        val stoppedForNextTick: Boolean,
    )

    private enum class StandDown(
        val decision: String,
        val stopReason: String,
        val state: SupervisorState,
        val announces: Boolean,
        val resetsStartGate: Boolean,
    ) {
        SettingsTooNew("SettingsTooNew", "settings from a newer version", SupervisorState.SettingsTooNew, false, true),
        MasterOff("MasterDisabled", "master switch off", SupervisorState.Disabled, true, true),
        Pending("PadMode:Pending", "leaving TV pad mode", SupervisorState.WaitingForExternalController, true, false),
        HandheldDocked("PadMode:Handheld", "leaving TV pad mode", SupervisorState.HandheldDocked, true, false),
        HandheldUndocked("PadMode:Handheld", "leaving TV pad mode", SupervisorState.WaitingForDock, true, false),
        DaemonIncompatible(
            "DaemonIncompatible",
            "daemon protocol mismatch",
            SupervisorState.DaemonIncompatible,
            false,
            false,
        ),
        ;

        fun sleep(timing: SupervisorTiming): Long =
            when (this) {
                Pending, HandheldDocked -> timing.waitingForDeviceIntervalMs
                else -> timing.idleIntervalMs
            }

        companion object {
            fun notTvPad(
                mode: PadMode,
                docked: Boolean,
            ): StandDown =
                when {
                    mode == PadMode.Pending -> Pending
                    docked -> HandheldDocked
                    else -> HandheldUndocked
                }
        }
    }
}

private const val NANOS_PER_MS = 1_000_000L

private val AutoMirrorDecision.startsDaemon: Boolean
    get() = this is AutoMirrorDecision.Start || this is AutoMirrorDecision.Restart

private fun SupervisorEnvironment.healHiddenNodes() {
    runCatching { withDaemonLock { healOrphanedHideNodes() } }
        .onFailure { warn("heal orphaned hide nodes failed", it) }
}

private inline fun SupervisorEnvironment.logged(
    what: String,
    action: () -> Unit,
) {
    val from = System.nanoTime()
    try {
        action()
    } finally {
        logTime(what, from)
    }
}

private fun SupervisorEnvironment.logTime(
    what: String,
    fromNanos: Long,
) = log("$what took ${(System.nanoTime() - fromNanos) / NANOS_PER_MS} ms")

private fun SupervisorEnvironment.announcePads(
    announcer: PadAnnouncer,
    nowMs: Long,
    devices: List<ControllerDevice>,
    // The Player 1 of a running mirror, paused or not. The list alone can put another pad first.
    heldPlayerOne: ExtraPadSlot?,
    runtime: MirrorRuntimeState,
    settings: MirrorSettings,
    controller: DockController,
) {
    val playerOne =
        heldPlayerOne?.let {
            devices.heldPlayerOne(
                it,
                settings.controllerSlotIds,
                settings.favoriteExternalId,
                settings.manualExternalGuid,
            )
        } ?: playerOne(devices, settings)
    val players =
        runCatching {
            padNotices.players(settings, devices, playerOne, runtime.startedExtraPads)
        }.onFailure { warn("Could not name the controllers", it) }.getOrNull() ?: return
    // Player 1 is the Retroid itself when its own buttons play.
    val playing = if (controller == DockController.BuiltIn) players.filter { it.player != 1 } else players
    val connected = devices.filterNot { it.isInternal }.mapNotNull { it.stableId }.distinct()
    val notices = announcer.observe(nowMs, connected, playing)
    if (notices.isNotEmpty()) padNotices.announce(notices)
}

private fun SupervisorEnvironment.announceLowBatteries(
    announcer: PadAnnouncer,
    nowMs: Long,
    isOnDue: Boolean,
) {
    val low = announcer.lowBatteries(nowMs, isOnDue)
    if (low.isNotEmpty()) padNotices.announce(low)
}

private fun forwardedPadIds(
    allDevices: List<ControllerDevice>,
    runtime: MirrorRuntimeState,
): List<String> {
    val sources = listOfNotNull(runtime.source) + runtime.startedExtraPads.map { it.source }
    return allDevices.filter { it.path in sources }.mapNotNull { it.stableId }
}

/**
 * Whether a pad that plays this dock is among [devices]: Player 1's, or one assigned to Controllers
 * 2–4, which play without Player 1.
 */
internal fun preferredPadPresent(
    devices: List<ControllerDevice>,
    settings: MirrorSettings,
): Boolean {
    val local = devices.firstOrNull { it.isInternal } ?: return false
    return playerOne(devices, settings) != null ||
        SlotAssigner.assignWithoutPlayerOne(devices, local, settings.controllerSlotIds).isNotEmpty()
}

private fun playerOne(
    devices: List<ControllerDevice>,
    settings: MirrorSettings,
): ControllerDevice? {
    val local = devices.firstOrNull { it.isInternal } ?: return null
    return devices.selectPlayerOne(
        local,
        controllerSlotIds = settings.controllerSlotIds,
        manualGuid = settings.manualExternalGuid,
        manualName = settings.manualExternalName,
        favoriteId = settings.favoriteExternalId,
        manualId = settings.manualExternalId,
    )
}

/** How long the supervisor sleeps after each kind of tick, and how often it may launch. */
data class SupervisorTiming(
    val intervalMs: Long = 2_500L,
    val idleIntervalMs: Long = 8_000L,
    val waitingForDeviceIntervalMs: Long = 6_000L,
    val errorIntervalMs: Long = 15_000L,
    val restartThrottleMs: Long = 10_000L,
    val startRetryBackoffMs: Long = 60_000L,
    // Launches allowed inside the throttle window when the previous daemon died on arrival.
    val maxQuickStartRetries: Int = 2,
    // Just after the starting grace (1.5 s): the first tick that can tell a daemon that died on
    // arrival from one still coming up, so the earliest a quick retry can fire.
    val postLaunchCheckMs: Long = 1_800L,
    // The longest a closed app waits, docked, for a controller to be forwarded before it is reopened.
    val reopenWaitMs: Long = 10_000L,
)
