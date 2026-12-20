package com.odininputmirror

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.BondedGamepadReconnecter
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.pack.DockPadHookOrchestrator
import com.odininputmirror.data.pack.HookEventLog
import com.odininputmirror.data.pack.buildSlotSummary
import com.odininputmirror.domain.mode.ModeController
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.MirrorStatus
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.bounceAllowlistIds
import com.odininputmirror.domain.model.selectPlayerOne
import com.odininputmirror.domain.usecase.AutoMirrorDecision
import java.util.concurrent.atomic.AtomicBoolean

/** Keeps the dock mirror running: dock and pad changes, the master switch, and live settings. */
class InputMirrorSupervisorService : Service() {
    @Volatile
    private var running = false
    private var worker: Thread? = null
    private lateinit var graph: InputMirrorGraph
    private lateinit var notificationManager: NotificationManager

    // Read on the main thread when a notification is rebuilt; written on the worker.
    @Volatile
    private var supervisorState = SupervisorState.WaitingForDock

    @Volatile
    private var currentPadMode = PadMode.Handheld

    // Set on the main thread by a tile or in-app toggle; consumed on the worker, which recomputes
    // the effective mode from a fresh device list instead of this field's last value.
    private val modeToggleRequested = AtomicBoolean(false)

    // Worker thread only: last mode hooks ran for (TvPad enter/exit).
    private var padModeForHooks: PadMode? = null
    private lateinit var hookOrchestrator: DockPadHookOrchestrator

    // Worker thread only: avoids repeating the no-pad toast every tick.
    private var announcedPadMode: PadMode? = null
    private val eventHandler = Handler(Looper.getMainLooper())
    private var displayManager: DisplayManager? = null
    private var inputManager: InputManager? = null

    // The mirror notice currently on screen; touched only on the main thread.
    private var shownToast: Toast? = null

    // What the log last said, so it records changes rather than every tick. Worker thread only.
    private var loggedDock: Boolean? = null
    private var loggedDevices: String? = null
    private var loggedDecision: String? = null

    // The reset generation the current tick started from. Worker thread only.
    private var tickResetGeneration = 0L

    // Worker thread only.
    private val protocolGuard = DaemonProtocolGuard()

    // Polling alone meant a dock or a freshly connected pad waited out the current sleep — up to 8s
    // for the dock and 6s more for the pad — before the supervisor even looked. These listeners wake
    // it the moment the system reports either, and the intervals below remain only as a fallback.
    // Last dock verdict a display event produced; touched only on the main thread.
    private var lastDockSeen: Boolean? = null

    private val displayListener =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = wakeAfterDisplaySettles(connecting = true)

            override fun onDisplayRemoved(displayId: Int) = wakeAfterDisplaySettles(connecting = false)

            // Changes arrive for things that are not docking at all (brightness, refresh rate), so only
            // wake when the dock verdict itself flipped. It is read from DisplayManager alone, no PServer.
            override fun onDisplayChanged(displayId: Int) {
                val docked =
                    runCatching { graph.dockStateRepository.isDockActive() }
                        .onFailure { AppLog.w(TAG, "Could not read dock state after display change", it) }
                        .getOrNull()
                if (docked == null || docked != lastDockSeen) {
                    lastDockSeen = docked
                    wakeAfterDisplaySettles(connecting = docked == true)
                }
            }
        }

    private val inputDeviceListener =
        object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = wakeAfterDeviceSettles()

            override fun onInputDeviceRemoved(deviceId: Int) = wakeAfterDeviceSettles()

            override fun onInputDeviceChanged(deviceId: Int) = wakeAfterDeviceSettles()
        }

    // When the current tick began (elapsedRealtime); written by the worker, read by the watchdog.
    @Volatile
    private var tickStartedAtMs = 0L

    // Main thread only: whether the current stall has already been reported.
    private var stallReported = false

    // Every privileged command is bounded, but a binder call into a wedged service is not, and a
    // worker stuck there would otherwise leave the notification claiming forwarding is fine.
    private val watchdogRunnable =
        object : Runnable {
            override fun run() {
                if (!running) return
                val stalledMs = SystemClock.elapsedRealtime() - tickStartedAtMs
                if (stalledMs > WATCHDOG_STALL_MS && !stallReported) {
                    stallReported = true
                    AppLog.w(TAG, "Supervisor tick has not finished for ${stalledMs / 1000}s")
                    updateSupervisorState(SupervisorState.Error)
                    postHookNotification(
                        "RP6 Dock Doctor is stuck",
                        "A system call has not returned for ${stalledMs / 1000} s. Undock, then reopen the app; " +
                            "if this keeps happening, share diagnostics from Settings.",
                    )
                } else if (stalledMs <= WATCHDOG_STALL_MS && stallReported) {
                    stallReported = false
                    AppLog.i(TAG, "Supervisor ticks resumed")
                }
                eventHandler.postDelayed(this, WATCHDOG_CHECK_MS)
            }
        }

    private val wakeRunnable = Runnable { MirrorStateStore.wake() }
    private val displayWakeRunnable = Runnable { MirrorStateStore.wake() }

    override fun onCreate() {
        super.onCreate()
        graph = InputMirrorGraph.of(this, forceDockMode = BuildConfig.FORCE_DOCK_MODE_FOR_DEV)
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureNotificationChannel()
        // Guarded because this is a hard crash otherwise: a foreground start the framework refuses
        // (ForegroundServiceStartNotAllowedException) throws right here, and the runCatching around
        // startForegroundService in MainApplication is on the caller's side of the binder — it never
        // sees this. Taking the process down over a notification we could not post is the worse
        // outcome of the two, since everything the supervisor does still works without it.
        runCatching { startForeground(NOTIFICATION_ID, buildNotification(supervisorState)) }
            .onFailure { AppLog.w(TAG, "Could not enter the foreground", it) }
        registerSystemListeners()
    }

    private fun registerSystemListeners() {
        displayManager =
            getSystemService(DisplayManager::class.java)?.also { manager ->
                runCatching { manager.registerDisplayListener(displayListener, eventHandler) }
                    .onFailure { AppLog.w(TAG, "Could not listen for display changes", it) }
            }
        inputManager =
            getSystemService(InputManager::class.java)?.also { manager ->
                runCatching { manager.registerInputDeviceListener(inputDeviceListener, eventHandler) }
                    .onFailure { AppLog.w(TAG, "Could not listen for controller changes", it) }
            }
    }

    private fun unregisterSystemListeners() {
        eventHandler.removeCallbacks(wakeRunnable)
        eventHandler.removeCallbacks(displayWakeRunnable)
        displayManager?.let { manager ->
            runCatching { manager.unregisterDisplayListener(displayListener) }
                .onFailure { AppLog.w(TAG, "Could not stop listening for display changes", it) }
        }
        inputManager?.let { manager ->
            runCatching { manager.unregisterInputDeviceListener(inputDeviceListener) }
                .onFailure { AppLog.w(TAG, "Could not stop listening for controller changes", it) }
        }
        displayManager = null
        inputManager = null
    }

    /**
     * Wake the supervisor once the dock has settled. An HDMI link can drop and return within a
     * fraction of a second (a loose cable, the TV renegotiating); acting on each edge would stop and
     * restart the mirror — releasing the grab, showing the pad to the system — for a blink nobody
     * noticed. The tick runs [DISPLAY_SETTLE_MS] after the last display event and sees whatever
     * state stuck. Connect and disconnect use separate delays from settings so a TV waking from
     * sleep can debounce longer than a cable drop during plug-in.
     */
    private fun wakeAfterDisplaySettles(connecting: Boolean) {
        Thread({
            val settings = runCatching { graph.settingsRepository.getSettings() }.getOrNull()
            val delayMs =
                if (connecting) {
                    settings?.connectDebounceMs ?: DEFAULT_CONNECT_DEBOUNCE_MS
                } else {
                    settings?.disconnectDebounceMs ?: DEFAULT_DISCONNECT_DEBOUNCE_MS
                }
            eventHandler.post {
                eventHandler.removeCallbacks(displayWakeRunnable)
                eventHandler.postDelayed(displayWakeRunnable, delayMs)
            }
        }, "display-settle-settings").start()
    }

    /**
     * Wake the supervisor once the burst of input events a connect produces has died down.
     *
     * A pad connecting is not one event: the firmware republishes it under its own vendor id and
     * deletes the original node, so the framework reports an add, another add and a remove in quick
     * succession. Deciding on the first one can launch the daemon on the node about to vanish.
     * Every event pushes the wake back, so the tick runs [DEVICE_SETTLE_MS] after the last one.
     */
    private fun wakeAfterDeviceSettles() {
        eventHandler.removeCallbacks(wakeRunnable)
        eventHandler.postDelayed(wakeRunnable, DEVICE_SETTLE_MS)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        handleSupervisorIntent(intent)
        if (!running) {
            running = true
            tickStartedAtMs = SystemClock.elapsedRealtime()
            worker = Thread({ superviseMirror() }, "input-mirror-supervisor").also { it.start() }
            eventHandler.removeCallbacks(watchdogRunnable)
            eventHandler.postDelayed(watchdogRunnable, WATCHDOG_CHECK_MS)
        } else {
            // Already supervising: a start request now means the app changed something the
            // supervisor acts on (the automatic mirror switched on, say). Run the next tick at once
            // instead of finishing an idle sleep of up to 8s first.
            MirrorStateStore.wake()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterSystemListeners()
        eventHandler.removeCallbacks(watchdogRunnable)
        running = false
        val toJoin = worker
        toJoin?.interrupt()
        worker = null
        runCatching { toJoin?.join(1_500) }
        if (::graph.isInitialized) {
            runCatching { graph.bondedGamepadReconnecter.close() }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun superviseMirror() {
        try {
            superviseUntilStopped()
        } finally {
            // However the worker leaves — the unsupported return below, an interrupt, an unexpected
            // throw — the flag must stop claiming there is a supervisor behind it. Left true, the
            // service would sit in the foreground forever with onStartCommand refusing to start a
            // replacement because it believed one was already running.
            running = false
        }
    }

    private fun superviseUntilStopped() {
        // Without the PServerBinder service there is nothing to drive. Established HERE, on the
        // worker, because the probe blocks on a binder transact — the startup paths used to ask on
        // the main thread before starting us at all.
        if (!graph.isSupportedDevice) {
            // Stand down completely rather than idling. A stopped worker behind a live foreground
            // service would pin an ongoing notification the user cannot swipe away, saying only that
            // their device will never work. The screen surfaces that verdict on its own.
            AppLog.i(TAG, "PServerBinder is unavailable; the supervisor has nothing to drive")
            stopSelf()
            return
        }

        hookOrchestrator =
            graph.dockPadHookOrchestrator(
                object : DockPadHookOrchestrator.Callbacks {
                    override fun postNotification(
                        title: String,
                        text: String,
                    ) {
                        eventHandler.post { postHookNotification(title, text) }
                    }

                    override fun requestMirrorStart() {
                        // Mirror start is owned by ModeController + ResolveAutoMirrorDecisionUseCase.
                    }

                    override fun requestMirrorStop() {
                        stopMirror("hook requested stop")
                    }
                },
            )

        val startGate =
            MirrorStartGate(
                restartThrottleMs = RESTART_THROTTLE_MS,
                deliveryFailureBackoffMs = START_RETRY_BACKOFF_MS,
                maxQuickRetries = MAX_QUICK_START_RETRIES,
            )
        val announcer = MirrorStartAnnouncer()
        val liveSettingsWatch = LiveSettingsWatch()
        var heldGeneration: Long? = null
        var sleepMs = SUPERVISOR_INTERVAL_MS
        // Grace is measured from boot (elapsedRealtime ≈ 0), not from this worker start, so a
        // START_STICKY restart minutes later does not re-impose the quiet period.
        AppLog.i(TAG, "Supervisor started (boot grace ${SupervisorBootGrace.MS}ms from boot)")

        while (running) {
            try {
                val now = SystemClock.elapsedRealtime()
                tickStartedAtMs = now
                // Read before the settings, so a reset that lands after this read is caught below.
                tickResetGeneration = graph.resetGeneration
                val settings = graph.settingsRepository.getSettings()
                val dockActive = graph.dockStateRepository.isDockActive()
                val inBootGrace = SupervisorBootGrace.inGracePeriod(now)
                // Enumerate controllers only when the result is actually consumed: docked (the
                // auto-mirror decision below reads the list) or the UI is on-screen (it renders the
                // list for setup). Undocked with the UI hidden, this is the one privileged PServer
                // call per tick that nobody reads — skip it so a pocketed handheld isn't spawning a
                // subprocess every idle tick. The undocked decision uses an empty list regardless.
                val allDevices =
                    when {
                        !dockActive && !MirrorStateStore.uiVisible -> emptyList()
                        else ->
                            runCatching { graph.inputDeviceRepository.getConnectedControllers() }
                                .getOrElse { error ->
                                    AppLog.w(TAG, "Could not list controllers", error)
                                    // Undock must still reach the stop below. A docked listing failure is a
                                    // tick failure: there is no mode decision without the device list.
                                    if (dockActive) throw error
                                    emptyList()
                                }
                    }
                val runtime = graph.runtimeRepository.getRuntime()
                if (!graph.settingsRepository.isSchemaSupported()) {
                    // Settings from a newer version mean nothing reliable to this one: no allowlist,
                    // no extras, no mirror — only putting back what is running, until the user resets.
                    logDecision("SettingsTooNew")
                    val runningNow = graph.processRepository.isRunning()
                    if (runningNow || runtime.expectedRunning) stopMirror("settings from a newer version")
                    publishSnapshot(
                        settings,
                        dockActive,
                        allDevices,
                        graph.processRepository.isRunning(),
                        currentPadMode,
                    )
                    startGate.reset()
                    updateSupervisorState(SupervisorState.SettingsTooNew)
                    sleepMs = SUPERVISOR_IDLE_INTERVAL_MS
                    MirrorStateStore.awaitNextTick(sleepMs)
                    continue
                }
                val configuredPadIds =
                    bounceAllowlistIds(
                        settings.controllerSlotIds,
                        settings.manualExternalId,
                    )
                // Always, including when the list is empty, so a removed slot entry is dropped from
                // the bounce allowlist instead of living there forever.
                runCatching {
                    graph.withDaemonLock {
                        if (!resetSinceTickStarted()) graph.bondedGamepadReconnecter.remember(configuredPadIds)
                    }
                }.onFailure { AppLog.w(TAG, "remember bonded pads failed", it) }
                val mirroringEnabled = settings.masterEnabled && settings.autoMirrorEnabled
                runCatching { graph.bondedGamepadReconnecter.finishPendingEnable() }
                    .onFailure { AppLog.w(TAG, "Bluetooth pending enable failed", it) }
                if (dockActive && mirroringEnabled) {
                    runCatching { graph.bondedGamepadReconnecter.reconnectIfNeeded() }
                        .onFailure { AppLog.w(TAG, "Bluetooth reconnect failed", it) }
                } else if (!dockActive) {
                    graph.bondedGamepadReconnecter.endDockSession()
                }
                val mirrorRunning = graph.processRepository.isRunning()
                startGate.observe(now, mirrorRunning)
                // While nothing is running, heal any node a crashed daemon left hidden so a stuck,
                // invisible external controller can recover on its own (no-op unless there's a
                // hidden-state record to restore).
                if (!mirrorRunning) {
                    runCatching { graph.withDaemonLock { graph.processRepository.healOrphanedHideNodes() } }
                        .onFailure { AppLog.w(TAG, "heal orphaned hide nodes failed", it) }
                }
                publishSnapshot(settings, dockActive, allDevices, mirrorRunning, currentPadMode)
                logChanges(dockActive, allDevices, dockActive || MirrorStateStore.uiVisible)

                // Keep manualModeOverride across undock so TV Pad Mode can be set ahead of time.
                var activeSettings = settings

                val toggleMode = modeToggleRequested.getAndSet(false)
                if (!activeSettings.masterEnabled) {
                    logDecision("MasterDisabled")
                    if (padModeForHooks == PadMode.TvPad) {
                        hookOrchestrator.onPadModeChanged(PadMode.TvPad, PadMode.Handheld, activeSettings)
                    }
                    if (padModeForHooks != null) {
                        hookOrchestrator.onMasterDisabled(activeSettings)
                        padModeForHooks = null
                    } else {
                        // Started with the master already off: extras a previous process left
                        // applied are restored here, since no transition will ever run.
                        hookOrchestrator.reconcile(PadMode.Handheld, now)
                    }
                    graph.rumbleBridge.setEnabled(false, activeSettings.rumbleStrength)
                    val dockDevices = if (dockActive) allDevices else emptyList()
                    val (manualForceTvPad, manualForceHandheld) =
                        ModeController.manualForceFlags(activeSettings.manualModeOverride)
                    currentPadMode =
                        ModeController.desiredMode(
                            displayConnected = dockActive,
                            preferredPadPresent = preferredPadPresent(dockDevices, activeSettings),
                            manualForceTvPad = manualForceTvPad,
                            manualForceHandheld = manualForceHandheld,
                            autoEnabled = activeSettings.autoMirrorEnabled,
                        )
                    var runningNow = mirrorRunning
                    if (mirrorRunning || runtime.expectedRunning) {
                        stopMirror("master switch off")
                        runningNow = graph.processRepository.isRunning()
                    }
                    publishSnapshot(
                        graph.settingsRepository.getSettings(),
                        dockActive,
                        allDevices,
                        runningNow,
                        currentPadMode,
                    )
                    announce(announcer.next(runningNow))
                    startGate.reset()
                    updateSupervisorState(SupervisorState.Disabled)
                    sleepMs = SUPERVISOR_IDLE_INTERVAL_MS
                    MirrorStateStore.awaitNextTick(sleepMs)
                    continue
                }

                if (toggleMode) {
                    val present = preferredPadPresent(if (dockActive) allDevices else emptyList(), activeSettings)
                    val (forceTv, forceHandheld) = ModeController.manualForceFlags(activeSettings.manualModeOverride)
                    val effective =
                        ModeController.desiredMode(
                            displayConnected = dockActive,
                            preferredPadPresent = present,
                            manualForceTvPad = forceTv,
                            manualForceHandheld = forceHandheld,
                            autoEnabled = activeSettings.autoMirrorEnabled,
                        )
                    graph.settingsRepository.setManualModeOverride(ModeController.toggledManualOverride(effective))
                    activeSettings = graph.settingsRepository.getSettings()
                }

                val dockDevices = if (dockActive) allDevices else emptyList()
                val preferredPadPresent = preferredPadPresent(dockDevices, activeSettings)
                val (manualForceTvPad, manualForceHandheld) =
                    ModeController.manualForceFlags(activeSettings.manualModeOverride)
                val padMode =
                    ModeController.desiredMode(
                        displayConnected = dockActive,
                        preferredPadPresent = preferredPadPresent,
                        manualForceTvPad = manualForceTvPad,
                        manualForceHandheld = manualForceHandheld,
                        autoEnabled = activeSettings.autoMirrorEnabled,
                    )
                currentPadMode = padMode
                announcePadModeIfNeeded(padMode)
                if (padMode != padModeForHooks) {
                    hookOrchestrator.onPadModeChanged(padModeForHooks, padMode, activeSettings)
                    padModeForHooks = padMode
                }
                // The first tick after a start is (null -> Handheld), which is no transition, so
                // extras left applied by a killed, stopped, or replaced process are put back here.
                hookOrchestrator.reconcile(padMode, now)
                graph.rumbleBridge.setEnabled(
                    activeSettings.rumbleEnabled && padMode == PadMode.TvPad && mirrorRunning,
                    activeSettings.rumbleStrength,
                )

                if (!activeSettings.autoMirrorEnabled && activeSettings.manualModeOverride == null) {
                    logDecision("AutoMirrorDisabled")
                    var runningNow = mirrorRunning
                    if (mirrorRunning || runtime.expectedRunning) {
                        stopMirror("automatic mirror off")
                        runningNow = graph.processRepository.isRunning()
                        publishSnapshot(
                            graph.settingsRepository.getSettings(),
                            dockActive,
                            allDevices,
                            runningNow,
                            currentPadMode,
                        )
                    }
                    announce(announcer.next(runningNow))
                    // Switched off by the user: switching back on is a deliberate fresh start, not a
                    // flapping device, so it must not inherit the previous launch's throttle.
                    startGate.reset()
                    updateSupervisorState(SupervisorState.Disabled)
                    sleepMs = SUPERVISOR_IDLE_INTERVAL_MS
                    MirrorStateStore.awaitNextTick(sleepMs)
                    continue
                }

                if (padMode != PadMode.TvPad) {
                    logDecision("PadMode:$padMode")
                    var runningNow = mirrorRunning
                    if (mirrorRunning || runtime.expectedRunning) {
                        stopMirror("leaving TV pad mode")
                        runningNow = graph.processRepository.isRunning()
                        publishSnapshot(
                            graph.settingsRepository.getSettings(),
                            dockActive,
                            allDevices,
                            runningNow,
                            currentPadMode,
                        )
                    }
                    announce(announcer.next(runningNow))
                    updateSupervisorState(
                        when (padMode) {
                            PadMode.Pending -> SupervisorState.WaitingForExternalController
                            PadMode.Handheld ->
                                if (dockActive) SupervisorState.HandheldDocked else SupervisorState.WaitingForDock
                            PadMode.TvPad -> SupervisorState.Active
                        },
                    )
                    sleepMs = if (dockActive) SUPERVISOR_WAITING_FOR_DEVICE_INTERVAL_MS else SUPERVISOR_IDLE_INTERVAL_MS
                    MirrorStateStore.awaitNextTick(sleepMs)
                    continue
                }

                val protocolVerdict =
                    protocolGuard.observe(
                        if (mirrorRunning) graph.processRepository.daemonHandshake() else null,
                    )
                if (protocolVerdict == DaemonProtocolGuard.Verdict.Hold) {
                    logDecision("DaemonIncompatible")
                    if (mirrorRunning || runtime.expectedRunning) {
                        AppLog.w(TAG, "The bundled daemon reports another protocol; stopping it and holding")
                        stopMirror("daemon protocol mismatch")
                    }
                    publishSnapshot(
                        graph.settingsRepository.getSettings(),
                        dockActive,
                        allDevices,
                        graph.processRepository.isRunning(),
                        currentPadMode,
                    )
                    updateSupervisorState(SupervisorState.DaemonIncompatible)
                    sleepMs = SUPERVISOR_IDLE_INTERVAL_MS
                    MirrorStateStore.awaitNextTick(sleepMs)
                    continue
                }
                if (protocolVerdict == DaemonProtocolGuard.Verdict.Relaunch) {
                    AppLog.w(TAG, "The running daemon reports another protocol; relaunching the bundled one")
                }

                val devices = dockDevices
                val decision =
                    graph.resolveAutoMirrorDecision(
                        dockActive = dockActive,
                        devices = devices,
                        settings = activeSettings,
                        runtime = runtime,
                        mirrorRunning = mirrorRunning,
                        restartAllowed = startGate.isLaunchAllowed(now, mirrorRunning),
                        appliedGeneration =
                            if (mirrorRunning) {
                                graph.processRepository.appliedConfigGeneration()
                            } else {
                                null
                            },
                        // A daemon of another protocol is the wrong code running, exactly like one left
                        // over from an update: the same once-per-occurrence restart replaces it.
                        runningBinaryCurrent =
                            !mirrorRunning ||
                                (
                                    protocolVerdict == DaemonProtocolGuard.Verdict.Compatible &&
                                        graph.processRepository.isRunningBinaryCurrent()
                                ),
                    )

                logDecision(
                    when (decision) {
                        // Only these carry anything; the rest are objects whose toString is a hash.
                        is AutoMirrorDecision.Start, is AutoMirrorDecision.Restart ->
                            maskDecisionForLog(decision.toString())
                        else -> decision.javaClass.simpleName
                    },
                )

                var liveSettingsStoppedMirror = false
                when (decision) {
                    AutoMirrorDecision.StopForDock -> {
                        if (mirrorRunning || runtime.expectedRunning) {
                            stopMirror("dock disconnected")
                        }
                        // No gate reset here: a dock that flickers would otherwise earn a fresh,
                        // unthrottled start on every blink. A real redock still starts at once —
                        // a dead mirror is exactly what the quick retries are for.
                        updateSupervisorState(SupervisorState.WaitingForDock)
                        sleepMs = SUPERVISOR_IDLE_INTERVAL_MS
                    }
                    AutoMirrorDecision.WaitingForInternalController -> {
                        updateSupervisorState(SupervisorState.WaitingForInternalController)
                        sleepMs = SUPERVISOR_WAITING_FOR_DEVICE_INTERVAL_MS
                    }
                    AutoMirrorDecision.WaitingForExternalController -> {
                        updateSupervisorState(SupervisorState.WaitingForExternalController)
                        sleepMs = SUPERVISOR_WAITING_FOR_DEVICE_INTERVAL_MS
                    }
                    AutoMirrorDecision.StopForSourceChange -> {
                        stopMirror("external source changed")
                        // The user picked another pad; starting on it is not a retry of the old one.
                        startGate.reset()
                        // Stopped, so the next tick sees no mirror and simply waits for the pick.
                        updateSupervisorState(SupervisorState.WaitingForExternalController)
                        sleepMs = SUPERVISOR_WAITING_FOR_DEVICE_INTERVAL_MS
                    }
                    AutoMirrorDecision.WaitingForRestartThrottle -> {
                        if (supervisorState != SupervisorState.MirrorStartFailed) {
                            updateSupervisorState(SupervisorState.Restarting)
                        }
                        sleepMs = SUPERVISOR_INTERVAL_MS
                    }
                    AutoMirrorDecision.Running -> {
                        updateSupervisorState(SupervisorState.Active)
                        sleepMs = SUPERVISOR_INTERVAL_MS
                    }
                    AutoMirrorDecision.ApplyLiveSettings -> {
                        var stopped = false
                        when (liveSettingsWatch.next(settings.configGeneration)) {
                            LiveSettingsWatch.Action.Push -> {
                                var deliveryError: Throwable? = null
                                val delivered =
                                    runCatching {
                                        graph.processRepository.applyLiveSettings(
                                            settings,
                                            mappingFor(devices, runtime.source),
                                        )
                                    }.onFailure { deliveryError = it }.getOrDefault(false)
                                if (!delivered) {
                                    // The daemon is alive but deaf on its control channel. Stopping it
                                    // hands the next tick a clean start carrying the new options — the
                                    // restart path is still here, it is just the fallback now rather
                                    // than the mechanism.
                                    AppLog.w(
                                        TAG,
                                        "Could not deliver settings to the daemon; restarting it",
                                        deliveryError,
                                    )
                                    stopMirror("live settings undelivered")
                                    stopped = true
                                }
                            }
                            LiveSettingsWatch.Action.Restart -> {
                                // Delivered, but never adopted: the daemon is rejecting the document.
                                // A fresh one also gets the options as flags, so the change still lands.
                                AppLog.w(
                                    TAG,
                                    "The daemon never adopted config generation ${settings.configGeneration}; restarting it",
                                )
                                stopMirror("live settings rejected")
                                stopped = true
                            }
                            LiveSettingsWatch.Action.Hold -> {
                                // Said once per generation: this branch runs every tick while held.
                                if (heldGeneration != settings.configGeneration) {
                                    heldGeneration = settings.configGeneration
                                    AppLog.w(
                                        TAG,
                                        "Config generation ${settings.configGeneration} still not adopted after a restart; no more pushes",
                                    )
                                }
                            }
                        }
                        if (stopped) {
                            liveSettingsStoppedMirror = true
                            updateSupervisorState(SupervisorState.Restarting)
                        } else {
                            updateSupervisorState(SupervisorState.Active)
                        }
                        sleepMs = SUPERVISOR_INTERVAL_MS
                    }
                    is AutoMirrorDecision.Start -> {
                        if (inBootGrace) {
                            logDecision("BootGrace")
                            updateSupervisorState(SupervisorState.WaitingForExternalController)
                            sleepMs = SUPERVISOR_INTERVAL_MS
                        } else {
                            val request = decision.request.copy(mapping = mappingFor(devices, decision.request.source))
                            updateSupervisorState(SupervisorState.Starting)
                            val delivered = startMirror(request)
                            if (delivered == true) {
                                updateSupervisorState(SupervisorState.Active)
                            }
                            if (delivered != null) {
                                startGate.onLaunch(now, delivered)
                                announcer.onLaunch(delivered)
                            }
                            sleepMs = if (delivered == true) POST_LAUNCH_CHECK_MS else SUPERVISOR_INTERVAL_MS
                        }
                    }
                    is AutoMirrorDecision.Restart -> {
                        if (inBootGrace) {
                            logDecision("BootGrace")
                            updateSupervisorState(SupervisorState.WaitingForExternalController)
                            sleepMs = SUPERVISOR_INTERVAL_MS
                        } else {
                            val request = decision.request.copy(mapping = mappingFor(devices, decision.request.source))
                            updateSupervisorState(SupervisorState.Restarting)
                            stopMirror("restart")
                            val delivered = startMirror(request)
                            if (delivered == true) {
                                updateSupervisorState(SupervisorState.Active)
                                if (protocolVerdict ==
                                    DaemonProtocolGuard.Verdict.Relaunch
                                ) {
                                    protocolGuard.onRelaunched()
                                }
                            }
                            if (delivered != null) {
                                startGate.onLaunch(now, delivered)
                                announcer.onLaunch(delivered)
                            }
                            sleepMs = if (delivered == true) POST_LAUNCH_CHECK_MS else SUPERVISOR_INTERVAL_MS
                        }
                    }
                }
                var runningNow = mirrorRunning
                if (decision.changesMirror() || liveSettingsStoppedMirror) {
                    // The snapshot above was taken before this tick acted. Publish the outcome now so
                    // the screen shows the mirror started or stopped without waiting a whole tick.
                    // isRunning() is file-based (heartbeat, starting grace), no PServer call.
                    runningNow = graph.processRepository.isRunning()
                    publishSnapshot(
                        graph.settingsRepository.getSettings(),
                        dockActive,
                        allDevices,
                        runningNow,
                        currentPadMode,
                    )
                }
                announce(announcer.next(runningNow))
            } catch (interrupted: InterruptedException) {
                // onDestroy interrupted us mid-tick (e.g. during shell IO); exit without publishing
                // a stale Error notification for a service that is already gone.
                break
            } catch (failure: Exception) {
                // Keep the supervisor alive; transient root/device failures are expected during reconnects.
                AppLog.w(TAG, "Supervisor tick failed", failure)
                updateSupervisorState(SupervisorState.Error)
                sleepMs = SUPERVISOR_ERROR_INTERVAL_MS
            }

            try {
                MirrorStateStore.awaitNextTick(sleepMs)
            } catch (_: InterruptedException) {
                break
            }
        }
    }

    /**
     * Record what the supervisor saw, only when it changed.
     *
     * The device list is the line a "my controller is not detected" report turns on: it says what the
     * app kept, what it called internal and which node it would mirror. Skipped when this tick did not
     * enumerate (undocked, screen hidden), where an empty list means "did not look", not "none".
     */
    private fun logChanges(
        dockActive: Boolean,
        devices: List<ControllerDevice>,
        enumerated: Boolean,
    ) {
        if (dockActive != loggedDock) {
            loggedDock = dockActive
            AppLog.i(TAG, if (dockActive) "Dock: active" else "Dock: inactive")
        }
        if (!enumerated) return
        val summary =
            if (devices.isEmpty()) {
                "  (None)"
            } else {
                devices.joinToString("\n") { device ->
                    "  ${if (device.isInternal) "internal" else "external"} \"${device.name}\" ${device.path} " +
                        "guid=${device.guid}" +
                        (if (device.isKnownInternal) " known" else "") +
                        (device.hideNodePath?.let { " hide=$it" } ?: "") +
                        (device.mappingKey?.let { " key=$it" } ?: "") +
                        (device.stableId?.let { " id=${maskStableIdForLog(it)}" } ?: "")
                }
            }
        if (summary != loggedDevices) {
            loggedDevices = summary
            AppLog.i(TAG, "Controllers:\n$summary")
        }
    }

    /** Mask MAC/serial in supervisor logs; keep enough to tell pads apart. */
    private fun maskStableIdForLog(stableId: String): String {
        val raw = stableId.removePrefix("uniq/")
        val mac = BondedGamepadReconnecter.normalizeMac(raw)
        if (mac != null) {
            val parts = mac.split(":")
            return "uniq/${parts.take(3).joinToString(":")}:##:##:##"
        }
        if (raw.length <= 4) return "uniq/****"
        return "uniq/…${raw.takeLast(4)}"
    }

    private fun maskDecisionForLog(decision: String): String =
        Regex("uniq/[^,\\s)\\]]+").replace(decision) { match -> maskStableIdForLog(match.value) }

    private fun logDecision(decision: String) {
        if (decision != loggedDecision) {
            loggedDecision = decision
            AppLog.i(TAG, "Decision: $decision")
        }
    }

    private fun AutoMirrorDecision.changesMirror(): Boolean =
        when (this) {
            is AutoMirrorDecision.Start,
            is AutoMirrorDecision.Restart,
            AutoMirrorDecision.StopForDock,
            AutoMirrorDecision.StopForSourceChange,
            -> true
            else -> false
        }

    private fun publishSnapshot(
        settings: MirrorSettings,
        dockActive: Boolean,
        devices: List<ControllerDevice>,
        mirrorRunning: Boolean,
        padMode: PadMode,
    ) {
        val runtime = graph.runtimeRepository.getRuntime()
        MirrorStateStore.publish(
            devices = devices,
            status =
                MirrorStatus(
                    running = mirrorRunning,
                    expectedRunning = runtime.expectedRunning,
                    source = runtime.source,
                    target = runtime.target,
                    sourceGuid = runtime.sourceGuid,
                    targetGuid = runtime.targetGuid,
                    homeAsBack = settings.homeAsBack,
                    comboHoldKillApp = settings.comboHoldKillApp,
                    virtualMouse = settings.virtualMouse,
                    autoMirrorEnabled = settings.autoMirrorEnabled,
                    docked = dockActive,
                    manualInternalGuid = settings.manualInternalGuid,
                    manualExternalGuid = settings.manualExternalGuid,
                    manualExternalName = settings.manualExternalName,
                    manualExternalId = settings.manualExternalId,
                    favoriteExternalId = settings.favoriteExternalId,
                    favoriteExternalName = settings.favoriteExternalName,
                    controllerSlotIds = settings.controllerSlotIds,
                    padMode = padMode.name,
                    manualModeOverride = settings.manualModeOverride?.name,
                    slotSummary = buildSlotSummary(devices, settings, runtime.startedExtraPads),
                    hookEventLog = HookEventLog.snapshot(),
                    masterEnabled = settings.masterEnabled,
                    daemonIncompatible = protocolGuard.isHolding,
                    settingsTooNew = !graph.settingsRepository.isSchemaSupported(),
                ),
        )
    }

    private fun postHookNotification(
        title: String,
        text: String,
    ) {
        runCatching {
            val notification =
                Notification
                    .Builder(this, NOTIFICATION_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_mirror)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setAutoCancel(true)
                    .build()
            notificationManager.notify(HOOK_NOTIFICATION_ID, notification)
        }.onFailure { AppLog.w(TAG, "Hook notify failed", it) }
    }

    /**
     * The binding table for whichever controller is about to be mirrored.
     *
     * Keyed from the device list, because a profile belongs to the REAL controller and only the
     * device list knows which real device is behind the source path — the source itself is the
     * firmware's twin, whose identity every external pad shares. Resolved fresh on every push.
     */
    private fun mappingFor(
        devices: List<ControllerDevice>,
        sourcePath: String?,
    ): ControllerMapping {
        if (sourcePath == null) return ControllerMapping()
        val key =
            devices.firstOrNull { it.path == sourcePath }?.mappingKey
                ?: return ControllerMapping()
        return graph.bindingsFor(key, sourcePath)
    }

    private fun stopMirror(reason: String) {
        runCatching { graph.withDaemonLock { graph.stopMirror() } }
            .onFailure { AppLog.w(TAG, "stopMirror failed ($reason)", it) }
    }

    private fun resetSinceTickStarted() = graph.resetGeneration != tickResetGeneration

    /**
     * True when started, false when the start failed, null without trying when a reset landed after
     * this tick read its settings. A skipped start is not a failed launch: no backoff, no notice.
     */
    private fun startMirror(request: MirrorStartRequest): Boolean? =
        runCatching {
            graph.withDaemonLock {
                if (resetSinceTickStarted()) {
                    AppLog.i(TAG, "Skipped start: RP6 Dock Doctor was reset during this tick")
                    null
                } else {
                    graph.startMirror(request)
                    true
                }
            }
        }.getOrElse { failure ->
            AppLog.w(TAG, "Mirror start failed for ${request.source} -> ${request.target}", failure)
            updateSupervisorState(SupervisorState.MirrorStartFailed)
            false
        }

    /**
     * A plain text toast, on purpose: it needs no permission, is allowed from a background service,
     * and on Android 12+ the system draws it with the app's icon next to the text. A custom-view
     * toast is blocked from the background, and a heads-up notification is exactly what game modes
     * suppress mid-game.
     *
     * A new notice replaces ours still on screen instead of queueing behind it: Android shows toasts
     * one after another, so a quick off-then-on would otherwise surface seconds late, out of step
     * with the mirror.
     */
    private fun handleSupervisorIntent(intent: Intent?) {
        if (!::graph.isInitialized) {
            return
        }
        val action = intent?.action
        Thread({
            when (action) {
                InputMirrorSupervisorIntents.ACTION_FORCE_TV_PAD ->
                    graph.settingsRepository.setManualModeOverride(PadMode.TvPad)
                InputMirrorSupervisorIntents.ACTION_FORCE_HANDHELD ->
                    graph.settingsRepository.setManualModeOverride(PadMode.Handheld)
                InputMirrorSupervisorIntents.ACTION_TOGGLE_MODE -> modeToggleRequested.set(true)
                else -> return@Thread
            }
            if (running) {
                eventHandler.post {
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(supervisorState))
                }
            }
            MirrorStateStore.wake()
        }, "supervisor-intent").start()
    }

    private fun preferredPadPresent(
        devices: List<ControllerDevice>,
        settings: MirrorSettings,
    ): Boolean {
        val local = devices.firstOrNull { it.isInternal } ?: return false
        return devices.selectPlayerOne(
            local,
            controllerSlotIds = settings.controllerSlotIds,
            manualGuid = settings.manualExternalGuid,
            manualName = settings.manualExternalName,
            favoriteId = settings.favoriteExternalId,
            manualId = settings.manualExternalId,
        ) != null
    }

    private fun announcePadModeIfNeeded(mode: PadMode) {
        if (mode == announcedPadMode) {
            return
        }
        announcedPadMode = mode
        if (mode != PadMode.Pending) {
            return
        }
        val text = getString(R.string.no_pad_while_docked)
        AppLog.i(TAG, "Pad mode notice: $mode")
        eventHandler.post {
            if (running) {
                runCatching {
                    shownToast?.cancel()
                    shownToast =
                        Toast
                            .makeText(applicationContext, text, Toast.LENGTH_SHORT)
                            .also { it.show() }
                }.onFailure { AppLog.w(TAG, "Could not show the no-pad notice", it) }
            }
        }
    }

    private fun announce(notice: MirrorStartAnnouncer.Notice?) {
        val text =
            when (notice) {
                MirrorStartAnnouncer.Notice.On -> R.string.mirror_on_notice
                MirrorStartAnnouncer.Notice.Off -> R.string.mirror_off_notice
                null -> return
            }
        AppLog.i(TAG, "Mirror notice: $notice")
        eventHandler.post {
            if (running) {
                runCatching {
                    shownToast?.cancel()
                    shownToast =
                        Toast
                            .makeText(applicationContext, getString(text), Toast.LENGTH_SHORT)
                            .also { it.show() }
                }.onFailure { AppLog.w(TAG, "Could not show the mirror notice", it) }
            }
        }
    }

    private fun updateSupervisorState(state: SupervisorState) {
        // An interrupt does not abort a binder transact already in flight, so a tick that was mid-call
        // when onDestroy ran finishes and arrives here afterwards. Posting then re-creates an ongoing
        // notification for a service the framework has already torn down — and ongoing means the user
        // cannot swipe it away.
        if (!running || supervisorState == state) {
            return
        }
        supervisorState = state
        notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    "Controller forwarding",
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    private fun buildNotification(state: SupervisorState): Notification {
        val builder =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }

        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingIntentFlags =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        val pendingIntent = PendingIntent.getActivity(this, 0, launchIntent, pendingIntentFlags)

        val contentText =
            when {
                // A stale Pending mode must not hide "RP6 Dock Doctor is off" after the master switch
                // is turned off while the supervisor was still waiting for a pad.
                state == SupervisorState.Disabled -> state.notificationText
                currentPadMode == PadMode.Pending -> getString(R.string.no_pad_while_docked)
                currentPadMode == PadMode.Handheld && state == SupervisorState.HandheldDocked ->
                    getString(R.string.mode_handheld)
                else -> state.notificationText
            }

        return builder
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_stat_mirror)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .addAction(
                Notification.Action
                    .Builder(
                        null,
                        getString(R.string.notif_action_tv_pad),
                        supervisorActionPendingIntent(InputMirrorSupervisorIntents.ACTION_FORCE_TV_PAD, 1),
                    ).build(),
            ).addAction(
                Notification.Action
                    .Builder(
                        null,
                        getString(R.string.notif_action_handheld),
                        supervisorActionPendingIntent(InputMirrorSupervisorIntents.ACTION_FORCE_HANDHELD, 2),
                    ).build(),
            ).build()
    }

    private fun supervisorActionPendingIntent(
        action: String,
        requestCode: Int,
    ): PendingIntent {
        val intent = InputMirrorSupervisorIntents.supervisorIntent(this, action)
        val flags =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        return PendingIntent.getService(this, requestCode, intent, flags)
    }

    private enum class SupervisorState(
        val notificationText: String,
    ) {
        WaitingForDock("Waiting for external display"),
        Disabled("RP6 Dock Doctor is off"),

        // Device-neutral wording: support is gated on the PServerBinder service existing, not on a
        // model list, so naming one handheld here would be wrong on any other that qualifies.
        WaitingForInternalController("Waiting for built-in controller"),
        WaitingForExternalController("Waiting for external controller"),
        HandheldDocked("Using built-in controller while docked"),
        Starting("Starting controller forwarding"),
        Active("Controller forwarding active"),
        Restarting("Restarting controller forwarding"),
        MirrorStartFailed(
            "Could not start forwarding — reconnect the controller or open the app and share diagnostics",
        ),
        Error("Forwarding error — open the app and share diagnostics"),
        DaemonIncompatible("Forwarding is off: this build's daemon does not match the app — reinstall it"),
        SettingsTooNew("Forwarding is off: settings are from a newer version — open the app to reset them"),
    }

    companion object {
        private const val TAG = "InputMirrorSupervisor"
        private const val NOTIFICATION_ID = 1001
        private const val HOOK_NOTIFICATION_ID = 1002
        const val NOTIFICATION_CHANNEL_ID = "input_mirror_supervisor"
        private const val SUPERVISOR_INTERVAL_MS = 2500L
        private const val SUPERVISOR_IDLE_INTERVAL_MS = 8000L
        private const val SUPERVISOR_WAITING_FOR_DEVICE_INTERVAL_MS = 6000L
        private const val SUPERVISOR_ERROR_INTERVAL_MS = 15000L
        private const val WATCHDOG_CHECK_MS = 30_000L

        // The longest healthy gap is a 15 s sleep plus a tick of a few bounded commands.
        private const val WATCHDOG_STALL_MS = 120_000L
        private const val RESTART_THROTTLE_MS = 10000L
        private const val START_RETRY_BACKOFF_MS = 60000L

        // Launches allowed inside the throttle window when the previous daemon died on arrival.
        private const val MAX_QUICK_START_RETRIES = 2

        // Look again just after the starting grace (1.5s) runs out: that is the first tick that can
        // tell a daemon that died on arrival from one still coming up, and so the earliest a quick
        // retry can fire.
        private const val POST_LAUNCH_CHECK_MS = 1800L

        // Quiet period after the last controller event before the supervisor decides.
        // Identical BT pads (two 8BitDo N30s, etc.) connect seconds apart; a 250ms window
        // started the mirror/hide path on the first pad and broke pairing the second.
        private const val DEVICE_SETTLE_MS = 4000L

        // After boot the BT stack and pads are still reconnecting. Do not Start/hide until
        // this grace expires — otherwise one pad comes up, we grab it, and the second never
        // finishes HID connect.
        private const val DEFAULT_CONNECT_DEBOUNCE_MS = 300L
        private const val DEFAULT_DISCONNECT_DEBOUNCE_MS = 750L
    }
}
