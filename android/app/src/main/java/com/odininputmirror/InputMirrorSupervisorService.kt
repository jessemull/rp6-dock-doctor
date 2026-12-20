package com.odininputmirror

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.IBinder
import android.os.SystemClock
import android.widget.Toast
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.BondedGamepadReconnecter
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.pack.DockPadHookOrchestrator
import com.odininputmirror.data.pack.HookEventLog
import com.odininputmirror.data.pack.buildSlotSummary
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.MirrorStatus
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.supervisor.MirrorStartAnnouncer
import com.odininputmirror.domain.supervisor.Supervisor
import com.odininputmirror.domain.supervisor.SupervisorBootGrace
import com.odininputmirror.domain.supervisor.SupervisorEnvironment
import com.odininputmirror.domain.supervisor.SupervisorState
import com.odininputmirror.domain.supervisor.SupervisorWatchdog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Android shell around [Supervisor]: the foreground notification, toasts, system listeners that
 * wake it, and the one coroutine scope every piece of work here runs in.
 */
class InputMirrorSupervisorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var loop: Job? = null
    private var deviceSettle: Job? = null
    private var displaySettle: Job? = null
    private var watchdog: Job? = null

    // Set in onDestroy. A tick already inside a binder call finishes after the scope is cancelled,
    // and a notification posted then would be an ongoing one the user cannot swipe away.
    @Volatile
    private var destroyed = false

    private lateinit var graph: InputMirrorGraph
    private lateinit var notificationManager: NotificationManager
    private lateinit var supervisor: Supervisor

    // Created on the first tick, after the support check: loading packs posts notifications.
    private val hooks: DockPadHookOrchestrator by lazy {
        graph.dockPadHookOrchestrator(
            object : DockPadHookOrchestrator.Callbacks {
                override fun postNotification(
                    title: String,
                    text: String,
                ) {
                    scope.launch { postHookNotification(title, text) }
                }

                override fun requestMirrorStop() = supervisor.stopMirror("hook requested stop")
            },
        )
    }

    @Volatile
    private var loopStartedAtMs = 0L

    // The mirror notice currently on screen; main thread only.
    private var shownToast: Toast? = null

    // What the log last said, so it records changes rather than every tick. Tick thread only.
    private var loggedDock: Boolean? = null
    private var loggedDevices: String? = null

    private var displayManager: DisplayManager? = null
    private var inputManager: InputManager? = null

    // Last dock verdict a display event produced; main thread only.
    private var lastDockSeen: Boolean? = null

    // Polling alone meant a dock or a freshly connected pad waited out the current sleep before the
    // supervisor even looked. These listeners wake it the moment the system reports either.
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

    override fun onCreate() {
        super.onCreate()
        graph = InputMirrorGraph.of(this, forceDockMode = BuildConfig.FORCE_DOCK_MODE_FOR_DEV)
        notificationManager = getSystemService(NotificationManager::class.java)
        supervisor = Supervisor(Environment())
        ensureNotificationChannel()
        // Guarded because this is a hard crash otherwise: a foreground start the framework refuses
        // (ForegroundServiceStartNotAllowedException) throws right here, and the runCatching around
        // startForegroundService in MainApplication is on the caller's side of the binder — it never
        // sees this. Taking the process down over a notification we could not post is the worse
        // outcome of the two, since everything the supervisor does still works without it.
        runCatching { startForeground(NOTIFICATION_ID, buildNotification(supervisor.state)) }
            .onFailure { AppLog.w(TAG, "Could not enter the foreground", it) }
        registerSystemListeners()
    }

    // A null handler delivers on the calling thread's looper: onCreate runs on the main thread.
    private fun registerSystemListeners() {
        displayManager =
            getSystemService(DisplayManager::class.java)?.also { manager ->
                runCatching { manager.registerDisplayListener(displayListener, null) }
                    .onFailure { AppLog.w(TAG, "Could not listen for display changes", it) }
            }
        inputManager =
            getSystemService(InputManager::class.java)?.also { manager ->
                runCatching { manager.registerInputDeviceListener(inputDeviceListener, null) }
                    .onFailure { AppLog.w(TAG, "Could not listen for controller changes", it) }
            }
    }

    private fun unregisterSystemListeners() {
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
     * noticed. The tick runs after the last display event and sees whatever state stuck. Connect and
     * disconnect use separate delays from settings so a TV waking from sleep can debounce longer
     * than a cable drop during plug-in.
     */
    private fun wakeAfterDisplaySettles(connecting: Boolean) {
        displaySettle?.cancel()
        displaySettle =
            scope.launch {
                val settings =
                    withContext(Dispatchers.IO) { runCatching { graph.settingsRepository.getSettings() }.getOrNull() }
                delay(
                    if (connecting) {
                        settings?.connectDebounceMs ?: DEFAULT_CONNECT_DEBOUNCE_MS
                    } else {
                        settings?.disconnectDebounceMs ?: DEFAULT_DISCONNECT_DEBOUNCE_MS
                    },
                )
                MirrorStateStore.wake()
            }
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
        deviceSettle?.cancel()
        deviceSettle =
            scope.launch {
                delay(DEVICE_SETTLE_MS)
                MirrorStateStore.wake()
            }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        handleSupervisorIntent(intent)
        if (loop?.isActive != true) {
            startSupervising()
        } else {
            // Already supervising: a start request now means the app changed something the
            // supervisor acts on. Run the next tick at once instead of finishing an idle sleep.
            MirrorStateStore.wake()
        }
        return START_STICKY
    }

    private fun startSupervising() {
        loopStartedAtMs = SystemClock.elapsedRealtime()
        loop = scope.launch(Dispatchers.IO) { superviseUntilStopped() }
        watchdog?.cancel()
        watchdog = scope.launch { watchForStalls() }
    }

    override fun onDestroy() {
        destroyed = true
        unregisterSystemListeners()
        scope.cancel()
        if (::graph.isInitialized) {
            runCatching { graph.bondedGamepadReconnecter.close() }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun superviseUntilStopped() {
        // Without the PServerBinder service there is nothing to drive. Established here, off the
        // main thread, because the probe blocks on a binder transact.
        if (!graph.isSupportedDevice) {
            // Stand down completely rather than idling: a foreground service with nothing behind it
            // would pin a notification the user cannot swipe away. The screen says why on its own.
            AppLog.i(TAG, "PServerBinder is unavailable; the supervisor has nothing to drive")
            stopSelf()
            return
        }
        // Grace is measured from boot, not from this start, so a START_STICKY restart minutes
        // later does not re-impose the quiet period.
        AppLog.i(TAG, "Supervisor started (boot grace ${SupervisorBootGrace.MS}ms from boot)")
        while (scope.isActive) {
            val sleepMs = supervisor.tick(SystemClock.elapsedRealtime(), MirrorStateStore.uiVisible)
            MirrorStateStore.awaitNextTick(sleepMs)
        }
    }

    private suspend fun watchForStalls() {
        val stalls = SupervisorWatchdog()
        while (scope.isActive) {
            delay(SupervisorWatchdog.CHECK_MS)
            if (loop?.isActive != true) return
            val startedAt = maxOf(supervisor.tickStartedAtMs, loopStartedAtMs)
            when (val event = stalls.check(SystemClock.elapsedRealtime(), startedAt)) {
                is SupervisorWatchdog.Event.Stalled -> {
                    AppLog.w(TAG, "Supervisor tick has not finished for ${event.seconds}s")
                    supervisor.reportStall()
                    postHookNotification(
                        "RP6 Dock Doctor is stuck",
                        "A system call has not returned for ${event.seconds} s. Undock, then reopen the app; " +
                            "if this keeps happening, share diagnostics from Settings.",
                    )
                }
                SupervisorWatchdog.Event.Resumed -> AppLog.i(TAG, "Supervisor ticks resumed")
                null -> Unit
            }
        }
    }

    private fun handleSupervisorIntent(intent: Intent?) {
        val action = intent?.action ?: return
        scope.launch(Dispatchers.IO) {
            when (action) {
                InputMirrorSupervisorIntents.ACTION_FORCE_TV_PAD ->
                    graph.settingsRepository.setManualModeOverride(PadMode.TvPad)
                InputMirrorSupervisorIntents.ACTION_FORCE_HANDHELD ->
                    graph.settingsRepository.setManualModeOverride(PadMode.Handheld)
                InputMirrorSupervisorIntents.ACTION_TOGGLE_MODE -> supervisor.requestModeToggle()
                else -> return@launch
            }
            if (loop?.isActive == true) showState(supervisor.state, force = true)
            MirrorStateStore.wake()
        }
    }

    private inner class Environment : SupervisorEnvironment {
        override fun settings() = graph.settingsRepository.getSettings()

        override fun isSchemaSupported() = graph.settingsRepository.isSchemaSupported()

        override fun isDocked() = graph.dockStateRepository.isDockActive()

        override fun listControllers() = graph.inputDeviceRepository.getConnectedControllers()

        override fun runtime() = graph.runtimeRepository.getRuntime()

        override fun isMirrorRunning() = graph.processRepository.isRunning()

        override fun daemonHandshake() = graph.processRepository.daemonHandshake()

        override fun appliedConfigGeneration() = graph.processRepository.appliedConfigGeneration()

        override fun isRunningBinaryCurrent() = graph.processRepository.isRunningBinaryCurrent()

        // Keyed from the device list, because a profile belongs to the REAL controller and only the
        // list knows which real device is behind the source path — the source itself is the
        // firmware's twin, whose identity every external pad shares.
        override fun mappingFor(
            devices: List<ControllerDevice>,
            sourcePath: String?,
        ): ControllerMapping {
            if (sourcePath == null) return ControllerMapping()
            val key = devices.firstOrNull { it.path == sourcePath }?.mappingKey ?: return ControllerMapping()
            return graph.bindingsFor(key, sourcePath)
        }

        override fun setManualModeOverride(mode: PadMode) = graph.settingsRepository.setManualModeOverride(mode)

        override fun applyLiveSettings(
            settings: MirrorSettings,
            mapping: ControllerMapping,
        ) = graph.processRepository.applyLiveSettings(settings, mapping)

        override fun startMirror(request: MirrorStartRequest) = graph.startMirror(request)

        override fun stopMirror() = graph.stopMirror()

        override fun healOrphanedHideNodes() = graph.processRepository.healOrphanedHideNodes()

        override fun resetGeneration() = graph.resetGeneration

        override fun <T> withDaemonLock(block: () -> T): T = graph.withDaemonLock(block)

        override fun rememberBondedPads(stableIds: List<String>) = graph.bondedGamepadReconnecter.remember(stableIds)

        override fun finishPendingBluetoothEnable() = graph.bondedGamepadReconnecter.finishPendingEnable()

        override fun reconnectBondedPads() {
            graph.bondedGamepadReconnecter.reconnectIfNeeded()
        }

        override fun endDockSession() = graph.bondedGamepadReconnecter.endDockSession()

        override fun onPadModeChanged(
            previous: PadMode?,
            current: PadMode,
            settings: MirrorSettings,
        ) = hooks.onPadModeChanged(previous, current, settings)

        override fun onMasterDisabled(settings: MirrorSettings) = hooks.onMasterDisabled(settings)

        override fun reconcileExtras(
            mode: PadMode,
            nowMs: Long,
        ) = hooks.reconcile(mode, nowMs)

        override fun setRumble(
            enabled: Boolean,
            strength: Int,
        ) = graph.rumbleBridge.setEnabled(enabled, strength)

        override fun publish(
            docked: Boolean,
            devices: List<ControllerDevice>,
            mirrorRunning: Boolean,
            padMode: PadMode,
            daemonIncompatible: Boolean,
        ) {
            val settings = graph.settingsRepository.getSettings()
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
                        docked = docked,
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
                        daemonIncompatible = daemonIncompatible,
                        settingsTooNew = !graph.settingsRepository.isSchemaSupported(),
                    ),
            )
        }

        override fun observed(
            docked: Boolean,
            devices: List<ControllerDevice>,
            enumerated: Boolean,
        ) = logChanges(docked, devices, enumerated)

        override fun showState(state: SupervisorState) = showState(state, force = false)

        override fun announce(notice: MirrorStartAnnouncer.Notice) {
            AppLog.i(TAG, "Mirror notice: $notice")
            showToast(
                getString(
                    when (notice) {
                        MirrorStartAnnouncer.Notice.On -> R.string.mirror_on_notice
                        MirrorStartAnnouncer.Notice.Off -> R.string.mirror_off_notice
                    },
                ),
            )
        }

        override fun announceNoPad() {
            AppLog.i(TAG, "Pad mode notice: ${PadMode.Pending}")
            showToast(getString(R.string.no_pad_while_docked))
        }

        override fun logDecision(decision: String) = AppLog.i(TAG, "Decision: ${maskDecisionForLog(decision)}")

        override fun log(message: String) = AppLog.i(TAG, message)

        override fun warn(
            message: String,
            error: Throwable?,
        ) = AppLog.w(TAG, message, error)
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
     * A plain text toast, on purpose: it needs no permission, is allowed from a background service,
     * and on Android 12+ the system draws it with the app's icon next to the text. A custom-view
     * toast is blocked from the background, and a heads-up notification is exactly what game modes
     * suppress mid-game.
     *
     * A new notice replaces ours still on screen instead of queueing behind it: Android shows toasts
     * one after another, so a quick off-then-on would otherwise surface seconds late, out of step
     * with the mirror.
     */
    private fun showToast(text: String) {
        scope.launch {
            if (destroyed) return@launch
            runCatching {
                shownToast?.cancel()
                shownToast = Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).also { it.show() }
            }.onFailure { AppLog.w(TAG, "Could not show the mirror notice", it) }
        }
    }

    private fun showState(
        state: SupervisorState,
        force: Boolean,
    ) {
        if (destroyed) return
        if (!force && loop?.isActive != true) return
        notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun ensureNotificationChannel() {
        notificationManager.createNotificationChannel(
            NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Controller forwarding",
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    private fun buildNotification(state: SupervisorState): Notification {
        val pendingIntent =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val padMode = if (::supervisor.isInitialized) supervisor.padMode else PadMode.Handheld
        val contentText =
            when {
                // A stale Pending mode must not hide "RP6 Dock Doctor is off" after the master switch
                // is turned off while the supervisor was still waiting for a pad.
                state == SupervisorState.Disabled -> notificationText(state)
                padMode == PadMode.Pending -> getString(R.string.no_pad_while_docked)
                padMode == PadMode.Handheld && state == SupervisorState.HandheldDocked ->
                    getString(R.string.mode_handheld)
                else -> notificationText(state)
            }

        return Notification
            .Builder(this, NOTIFICATION_CHANNEL_ID)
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
    ): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            InputMirrorSupervisorIntents.supervisorIntent(this, action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        private const val TAG = "InputMirrorSupervisor"
        private const val NOTIFICATION_ID = 1001
        private const val HOOK_NOTIFICATION_ID = 1002
        const val NOTIFICATION_CHANNEL_ID = "input_mirror_supervisor"

        // Quiet period after the last controller event before the supervisor decides.
        // Identical BT pads (two 8BitDo N30s, etc.) connect seconds apart; a 250ms window
        // started the mirror/hide path on the first pad and broke pairing the second.
        private const val DEVICE_SETTLE_MS = 4000L
        private const val DEFAULT_CONNECT_DEBOUNCE_MS = 300L
        private const val DEFAULT_DISCONNECT_DEBOUNCE_MS = 750L

        // Device-neutral wording: support is gated on the PServerBinder service existing, not on a
        // model list, so naming one handheld here would be wrong on any other that qualifies.
        private fun notificationText(state: SupervisorState): String =
            when (state) {
                SupervisorState.WaitingForDock -> "Waiting for external display"
                SupervisorState.Disabled -> "RP6 Dock Doctor is off"
                SupervisorState.WaitingForInternalController -> "Waiting for built-in controller"
                SupervisorState.WaitingForExternalController -> "Waiting for external controller"
                SupervisorState.HandheldDocked -> "Using built-in controller while docked"
                SupervisorState.Starting -> "Starting controller forwarding"
                SupervisorState.Active -> "Controller forwarding active"
                SupervisorState.Restarting -> "Restarting controller forwarding"
                SupervisorState.MirrorStartFailed ->
                    "Could not start forwarding — reconnect the controller or open the app and share diagnostics"
                SupervisorState.Error -> "Forwarding error — open the app and share diagnostics"
                SupervisorState.DaemonIncompatible ->
                    "Forwarding is off: this build's daemon does not match the app — reinstall it"
                SupervisorState.SettingsTooNew ->
                    "Forwarding is off: settings are from a newer version — open the app to reset them"
            }
    }
}
