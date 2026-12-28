package com.odininputmirror

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.IBinder
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.StringRes
import com.odininputmirror.data.AppLog
import com.odininputmirror.data.InputMirrorGraph
import com.odininputmirror.data.pack.DockPadHookOrchestrator
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.model.SupervisorView
import com.odininputmirror.domain.supervisor.DockSessionEnd
import com.odininputmirror.domain.supervisor.DockSessionStart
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

    // Held across the destroyed check and the notify it guards, which run on the tick thread.
    private val notifyLock = Any()

    private val dockDebouncer = DockDebouncer()

    private lateinit var graph: InputMirrorGraph
    private lateinit var notificationManager: NotificationManager
    private lateinit var supervisor: Supervisor

    // Created on the first tick, after the support check: loading packs posts notifications.
    private val hooks: DockPadHookOrchestrator by lazy {
        graph.dockPadHookOrchestrator(
            object : DockPadHookOrchestrator.Callbacks {
                override fun postNotification(
                    kind: DockPadHookOrchestrator.NoticeKind,
                    title: String,
                    text: String,
                ) {
                    val id =
                        when (kind) {
                            DockPadHookOrchestrator.NoticeKind.PackNotice -> PACK_NOTICE_NOTIFICATION_ID
                            DockPadHookOrchestrator.NoticeKind.PackProblem -> PACK_PROBLEM_NOTIFICATION_ID
                        }
                    scope.launch { postNotice(id, title, text) }
                }

                override fun postProblem(problem: DockPadHookOrchestrator.PackProblem) {
                    val (title, text) = problem.notice(this@InputMirrorSupervisorService)
                    scope.launch { postNotice(PACK_PROBLEM_NOTIFICATION_ID, title, text) }
                }

                override fun requestMirrorStop() = supervisor.stopMirror("hook requested stop")
            },
        )
    }

    // The privileged service has not answered yet, so there is no supervisor state to report.
    @Volatile
    private var waitingForService = false

    // Uptime, not elapsedRealtime: deep sleep pauses the loop too, and must not read as a stall.
    @Volatile
    private var loopStartedUptimeMs = 0L

    @Volatile
    private var tickStartedUptimeMs = 0L

    // The mirror notice currently on screen; main thread only.
    private var shownToast: Toast? = null

    // What the log last said, so it records changes rather than every tick. Tick thread only.
    private var loggedDock: Boolean? = null
    private var loggedDevices: String? = null

    private var displayManager: DisplayManager? = null
    private var inputManager: InputManager? = null

    // Last raw dock reading a display event produced; main thread only.
    private var lastDockSeen: Boolean? = null

    // These wake the supervisor when the system reports a dock or a controller, instead of leaving it
    // to the next poll.
    private val displayListener =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                noteDockReading()
                wakeAfterDisplaySettles(connecting = true)
            }

            override fun onDisplayRemoved(displayId: Int) {
                noteDockReading()
                wakeAfterDisplaySettles(connecting = false)
            }

            // Changes arrive for things that are not docking at all (brightness, refresh rate), so only
            // wake when the dock verdict itself flipped. It is read from DisplayManager alone, no PServer.
            override fun onDisplayChanged(displayId: Int) {
                val before = lastDockSeen
                val docked = noteDockReading()
                if (docked == null || docked != before) wakeAfterDisplaySettles(connecting = docked == true)
            }
        }

    private fun noteDockReading(): Boolean? {
        val docked =
            runCatching { graph.dockStateRepository.isDockActive() }
                .onFailure { AppLog.w(TAG, "Could not read dock state after a display event", it) }
                .getOrNull()
        lastDockSeen = docked
        if (docked != null) dockDebouncer.observe(docked, SystemClock.elapsedRealtime())
        return docked
    }

    private val inputDeviceListener =
        object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = wakeAfterDeviceSettles()

            override fun onInputDeviceRemoved(deviceId: Int) = wakeAfterDeviceSettles()

            override fun onInputDeviceChanged(deviceId: Int) = wakeAfterDeviceSettles()
        }

    override fun onCreate() {
        super.onCreate()
        graph = appGraph
        notificationManager = getSystemService(NotificationManager::class.java)
        supervisor = Supervisor(Environment())
        ensureNotificationChannel()
        // A foreground start the framework refuses (ForegroundServiceStartNotAllowedException) throws
        // here, not at the caller's startForegroundService, so it is caught here.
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
     * Wake the supervisor once the dock has settled. The tick itself holds the old verdict until a
     * new reading has lasted ([DockDebouncer]); this only brings a tick round when that delay is up.
     * Connect and disconnect use separate delays from settings.
     */
    private fun wakeAfterDisplaySettles(connecting: Boolean) {
        displaySettle?.cancel()
        displaySettle =
            scope.launch {
                val settings =
                    withContext(Dispatchers.IO) {
                        runCatching { graph.settingsRepository.getSettings() }
                            .onFailure { AppLog.w(TAG, "Could not read debounce settings", it) }
                            .getOrNull()
                    }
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
     * Every event pushes the wake back to [DEVICE_SETTLE_MS] after it. A periodic tick or a display
     * or screen wake can still decide in the middle of a burst.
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
        loopStartedUptimeMs = SystemClock.uptimeMillis()
        loop = scope.launch(Dispatchers.IO) { superviseUntilStopped() }
        watchdog?.cancel()
        watchdog = scope.launch { watchForStalls() }
    }

    override fun onDestroy() {
        synchronized(notifyLock) {
            destroyed = true
            // The notification goes with the service, so nothing is left reporting the problem.
            MirrorStateStore.publishProblem(null)
        }
        unregisterSystemListeners()
        scope.cancel()
        if (::graph.isInitialized) {
            runCatching { graph.bondedGamepadReconnecter.close() }
                .onFailure { AppLog.w(TAG, "Could not close the HID profile", it) }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun superviseUntilStopped() {
        // Without the PServerBinder service there is nothing to drive. Established here, off the
        // main thread, because the probe blocks on a binder transact.
        val service =
            awaitPrivilegedService(
                status = { graph.privilegedStatus },
                onWaiting = {
                    // Waiting is not a stall.
                    tickStartedUptimeMs = SystemClock.uptimeMillis()
                    if (!waitingForService) {
                        AppLog.w(TAG, "PServerBinder did not answer; trying again")
                        waitingForService = true
                        showState(supervisor.state, force = true)
                    }
                },
            )
        if (service != PrivilegedServiceStatus.Available) {
            // Stand down completely rather than idling: a foreground service with nothing behind it
            // would pin a notification the user cannot swipe away. The screen says why on its own.
            AppLog.i(TAG, "PServerBinder is unavailable; the supervisor has nothing to drive")
            // Nothing wakes the app when a silent service starts answering, so leave word of why.
            if (service == PrivilegedServiceStatus.Unresponsive) postServiceSilentNotice()
            stopSelf()
            return
        }
        notificationManager.cancel(SERVICE_SILENT_NOTIFICATION_ID)
        if (waitingForService) {
            waitingForService = false
            showState(supervisor.state, force = true)
        }
        // Grace is measured from boot, not from this start, so a START_STICKY restart minutes
        // later does not re-impose the quiet period.
        AppLog.i(TAG, "Supervisor started (boot grace ${SupervisorBootGrace.MS}ms from boot)")
        while (scope.isActive) {
            tickStartedUptimeMs = SystemClock.uptimeMillis()
            val sleepMs = supervisor.tick(SystemClock.elapsedRealtime(), MirrorStateStore.uiVisible)
            MirrorStateStore.awaitNextTick(sleepMs)
        }
    }

    private suspend fun watchForStalls() {
        val stalls = SupervisorWatchdog()
        while (scope.isActive) {
            delay(SupervisorWatchdog.CHECK_MS)
            if (loop?.isActive != true) return
            val startedAt = maxOf(tickStartedUptimeMs, loopStartedUptimeMs)
            when (val event = stalls.check(SystemClock.uptimeMillis(), startedAt)) {
                is SupervisorWatchdog.Event.Stalled -> {
                    AppLog.w(TAG, "Supervisor tick has not finished for ${event.seconds}s")
                    supervisor.reportStall()
                    postNotice(
                        STALL_NOTIFICATION_ID,
                        getString(R.string.notification_rp6_dock_doctor_is_stuck),
                        resources.getQuantityString(
                            R.plurals.notification_a_system_call_has_not,
                            event.seconds.toInt(),
                            event.seconds,
                        ),
                    )
                }
                SupervisorWatchdog.Event.Resumed -> {
                    AppLog.i(TAG, "Supervisor ticks resumed")
                    notificationManager.cancel(STALL_NOTIFICATION_ID)
                }
                null -> Unit
            }
        }
    }

    private fun handleSupervisorIntent(intent: Intent?) {
        if (intent?.action != InputMirrorSupervisorIntents.ACTION_SET_SESSION_CHOICE) return
        val choice = InputMirrorSupervisorIntents.sessionChoiceOf(intent) ?: return
        supervisor.requestSessionChoice(choice)
        MirrorStateStore.wake()
    }

    private inner class Environment : SupervisorEnvironment {
        override fun settings() = graph.settingsRepository.getSettings()

        override fun isSchemaSupported() = graph.settingsRepository.isSchemaSupported()

        override fun isDocked(): Boolean {
            val settings = graph.settingsRepository.getSettings()
            return dockDebouncer.verdict(
                graph.dockStateRepository.isDockActive(),
                SystemClock.elapsedRealtime(),
                settings.connectDebounceMs,
                settings.disconnectDebounceMs,
            )
        }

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

        override fun extraMappingsFor(
            devices: List<ControllerDevice>,
            extras: List<ExtraPadSlot>,
        ): Map<Int, ControllerMapping> =
            extras
                .mapNotNull { extra ->
                    val key = devices.firstOrNull { it.path == extra.source }?.mappingKey ?: return@mapNotNull null
                    extra.slot to graph.dockPadBindingsFor(key, extra.source)
                }.toMap()

        override fun applyLiveSettings(
            settings: MirrorSettings,
            mapping: ControllerMapping,
            extraMappings: Map<Int, ControllerMapping>,
        ) = graph.processRepository.applyLiveSettings(settings, mapping, extraMappings)

        override fun addExtraPads(
            joined: List<ExtraPadSlot>,
            all: List<ExtraPadSlot>,
        ): Boolean {
            if (!graph.processRepository.addExtraPads(joined)) return false
            graph.runtimeRepository.saveStartedExtraPads(all)
            return true
        }

        override fun startMirror(request: MirrorStartRequest) = graph.startMirror(request)

        override fun stopMirror() = graph.stopMirror()

        override fun healOrphanedHideNodes() = graph.processRepository.healOrphanedHideNodes()

        override fun resetGeneration() = graph.daemonLock.resetGeneration

        override fun <T> withDaemonLock(block: () -> T): T = graph.daemonLock.withLock(block)

        override fun rememberBondedPads(stableIds: List<String>) = graph.bondedGamepadReconnecter.remember(stableIds)

        override fun finishPendingBluetoothEnable() = graph.bondedGamepadReconnecter.finishPendingEnable()

        override fun reconnectBondedPads() {
            graph.bondedGamepadReconnecter.reconnectIfNeeded()
        }

        override fun endDockSession() = graph.bondedGamepadReconnecter.endDockSession()

        override fun onDockSessionStarted(
            reason: DockSessionStart,
            settings: MirrorSettings,
        ) = hooks.onDockSessionStarted(reason, settings)

        override fun onDockSessionEnded(
            reason: DockSessionEnd,
            settings: MirrorSettings,
        ) = hooks.onDockSessionEnded(reason, settings)

        override val pendingReopen: (() -> Unit)?
            get() = if (hooks.hasAppToReopen()) hooks::reopenClosedApp else null

        override var savedSessionChoice: DockController?
            get() = graph.sessionChoices.choice
            set(value) {
                graph.sessionChoices.choice = value
            }

        override fun reconcileExtras(
            sessionActive: Boolean,
            nowMs: Long,
        ) = hooks.reconcile(sessionActive, nowMs)

        override fun publish(
            docked: Boolean,
            devices: List<ControllerDevice>,
            mirrorRunning: Boolean,
            supervisor: SupervisorView,
        ) {
            val previous =
                MirrorStateStore.snapshot.value
                    ?.status
                    ?.supervisor
            MirrorStateStore.publish(
                devices = devices,
                status = graph.getMirrorStatus(running = mirrorRunning, docked = docked, supervisor = supervisor),
            )
            // The notification's text and switch action follow the pad mode and the session, which no
            // state change reports.
            if (previous?.padMode != supervisor.padMode ||
                previous.inDockSession != supervisor.inDockSession ||
                previous.sessionChoice != supervisor.sessionChoice
            ) {
                showState(this@InputMirrorSupervisorService.supervisor.state, force = false)
            }
        }

        override fun observed(
            docked: Boolean,
            devices: List<ControllerDevice>,
            enumerated: Boolean,
        ) {
            logChanges(docked, devices, enumerated)
            if (enumerated) {
                runCatching { graph.seenPads.noteConnected(devices) }
                    .onFailure { AppLog.w(TAG, "Could not remember connected pads", it) }
            }
        }

        override fun showState(state: SupervisorState) {
            synchronized(notifyLock) {
                if (!destroyed) MirrorStateStore.publishProblem(problemTextFor(state))
            }
            showState(state, force = false)
        }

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

        override fun logDecision(decision: String) = AppLog.i(TAG, "Decision: ${maskUniqIds(decision)}")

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
                        (device.mappingKey?.let { " key=${maskUniqIds(it.value)}" } ?: "") +
                        (device.stableId?.let { " id=${maskUniqIds(it)}" } ?: "")
                }
            }
        if (summary != loggedDevices) {
            loggedDevices = summary
            AppLog.i(TAG, "Controllers:\n$summary")
        }
    }

    private fun postNotice(
        id: Int,
        title: String,
        text: String,
    ) {
        runCatching {
            notificationManager.notify(id, noticeNotification(this, title, text))
        }.onFailure { AppLog.w(TAG, "Notice $id failed", it) }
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

    private fun postServiceSilentNotice() =
        postNotice(
            SERVICE_SILENT_NOTIFICATION_ID,
            getString(R.string.app_name),
            getString(R.string.notification_stopped_service_silent),
        )

    private fun showState(
        state: SupervisorState,
        force: Boolean,
    ) {
        if (!force && loop?.isActive != true) return
        val notification = buildNotification(state)
        synchronized(notifyLock) {
            if (!destroyed) notificationManager.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        notificationManager.createNotificationChannel(
            NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.notification_controller_forwarding),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    private fun buildNotification(state: SupervisorState): Notification {
        val pendingIntent = openAppIntent(this)
        val padMode = if (::supervisor.isInitialized) supervisor.padMode else PadMode.Handheld
        val contentText =
            getString(
                if (waitingForService) {
                    R.string.notification_waiting_for_system_service
                } else {
                    notificationTextFor(state, padMode)
                },
            )

        val builder =
            Notification
                .Builder(this, NOTIFICATION_CHANNEL_ID)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(contentText)
                .setSmallIcon(R.drawable.ic_stat_mirror)
                .setOngoing(true)
                .setContentIntent(pendingIntent)
        val playing = if (::supervisor.isInitialized) supervisor.sessionController else null
        if (playing != null) {
            val next = playing.other
            builder.addAction(
                Notification.Action
                    .Builder(
                        null,
                        getString(
                            if (next == DockController.BuiltIn) {
                                R.string.notif_action_switch_to_built_in
                            } else {
                                R.string.notif_action_switch_to_external
                            },
                        ),
                        PendingIntent.getService(
                            this,
                            SESSION_CHOICE_REQUEST_CODE,
                            InputMirrorSupervisorIntents.sessionChoiceIntent(this, next),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        ),
                    ).build(),
            )
        }
        return builder.build()
    }

    companion object {
        private const val TAG = "InputMirrorSupervisor"
        private const val NOTIFICATION_ID = 1001
        private const val PACK_NOTICE_NOTIFICATION_ID = 1002
        private const val PACK_PROBLEM_NOTIFICATION_ID = 1003
        private const val STALL_NOTIFICATION_ID = 1004
        private const val SERVICE_SILENT_NOTIFICATION_ID = 1005
        private const val SESSION_CHOICE_REQUEST_CODE = 1
        const val NOTIFICATION_CHANNEL_ID = "input_mirror_supervisor"

        // Quiet period after the last controller event before the supervisor decides.
        // Identical BT pads (two 8BitDo N30s, etc.) connect seconds apart; a 250ms window
        // started the mirror/hide path on the first pad and broke pairing the second.
        private const val DEVICE_SETTLE_MS = 4000L
        private const val DEFAULT_CONNECT_DEBOUNCE_MS = 300L
        private const val DEFAULT_DISCONNECT_DEBOUNCE_MS = 750L
    }
}

private fun openAppIntent(context: Context): PendingIntent =
    PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

/** A one-off notice: its whole text can be read when expanded, and a tap opens the app. */
internal fun noticeNotification(
    context: Context,
    title: String,
    text: String,
): Notification =
    Notification
        .Builder(context, InputMirrorSupervisorService.NOTIFICATION_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_mirror)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setContentIntent(openAppIntent(context))
        .setAutoCancel(true)
        .build()

// A pad mode can outlive the state it belonged to, such as Pending after a failed tick, so it only
// words the state it goes with.
@StringRes
internal fun notificationTextFor(
    state: SupervisorState,
    padMode: PadMode,
): Int =
    when {
        state == SupervisorState.WaitingForExternalController && padMode == PadMode.Pending ->
            R.string.no_pad_while_docked
        // Active on the Retroid's buttons is Players 2–4 being forwarded beside them.
        (state == SupervisorState.HandheldDocked || state == SupervisorState.Active) &&
            padMode == PadMode.Handheld -> R.string.mode_handheld
        else -> notificationText(state)
    }

/** The notification's words when [state] is a problem, or null. */
@StringRes
internal fun problemTextFor(state: SupervisorState): Int? =
    when (state) {
        SupervisorState.Error,
        SupervisorState.MirrorStartFailed,
        SupervisorState.DaemonIncompatible,
        SupervisorState.SettingsTooNew,
        -> notificationTextFor(state, PadMode.Handheld)
        else -> null
    }

// Device-neutral wording: support is gated on the PServerBinder service existing, not on a
// model list.
@StringRes
private fun notificationText(state: SupervisorState): Int =
    when (state) {
        SupervisorState.WaitingForDock -> R.string.notification_waiting_for_external_display
        SupervisorState.Disabled -> R.string.notification_rp6_dock_doctor_is_off
        SupervisorState.WaitingForExternalController -> R.string.mirror_waiting_for_external_controller
        SupervisorState.HandheldDocked -> R.string.notification_using_built_in_controller_while
        SupervisorState.Starting -> R.string.notification_starting_controller_forwarding
        SupervisorState.Active -> R.string.notification_controller_forwarding_active
        SupervisorState.Restarting -> R.string.notification_restarting_controller_forwarding
        SupervisorState.MirrorStartFailed ->
            R.string.notification_could_not_start_forwarding_reconnect
        SupervisorState.Error -> R.string.notification_forwarding_error_open_the_app
        SupervisorState.DaemonIncompatible ->
            R.string.notification_forwarding_is_off_this_build
        SupervisorState.SettingsTooNew ->
            R.string.notification_forwarding_is_off_settings_are
    }
