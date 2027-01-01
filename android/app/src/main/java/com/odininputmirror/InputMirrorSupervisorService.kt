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
import com.odininputmirror.data.ofPad
import com.odininputmirror.data.pack.DockPadHookOrchestrator
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ControllerMapping
import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.model.MirrorSettings
import com.odininputmirror.domain.model.MirrorStartRequest
import com.odininputmirror.domain.model.PadMode
import com.odininputmirror.domain.model.PrivilegedServiceStatus
import com.odininputmirror.domain.model.SupervisorView
import com.odininputmirror.domain.model.isOwnVirtualDockPad
import com.odininputmirror.domain.model.reseated
import com.odininputmirror.domain.pack.HookAction
import com.odininputmirror.domain.supervisor.DockSessionEnd
import com.odininputmirror.domain.supervisor.DockSessionStart
import com.odininputmirror.domain.supervisor.MirrorStartAnnouncer
import com.odininputmirror.domain.supervisor.PadAnnouncer
import com.odininputmirror.domain.supervisor.PadNotices
import com.odininputmirror.domain.supervisor.Supervisor
import com.odininputmirror.domain.supervisor.SupervisorBootGrace
import com.odininputmirror.domain.supervisor.SupervisorEnvironment
import com.odininputmirror.domain.supervisor.SupervisorState
import com.odininputmirror.ui.padPlayers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
                override fun postNotification(notice: HookAction) {
                    val (title, text) = notice.notice(this@InputMirrorSupervisorService)
                    scope.launch { postNotice(PACK_NOTICE_NOTIFICATION_ID, title, text) }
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

    // These wake the supervisor when the system reports a dock or a controller, instead of leaving it
    // to the next poll.
    private val wakeListeners =
        SystemWakeListeners(
            scope = scope,
            isDockActive = { graph.dockStateRepository.isDockActive() },
            onDockReading = { dockDebouncer.observe(it, SystemClock.elapsedRealtime()) },
            displaySettleMs = ::displaySettleMs,
            onDeviceChanged = { graph.inputDeviceRepository.controllersChanged() },
            wake = MirrorStateStore::wake,
        )

    override fun onCreate() {
        super.onCreate()
        graph = appGraph
        notificationManager = getSystemService(NotificationManager::class.java)
        supervisor = Supervisor(Environment())
        graph.padBatteries.listener = MirrorStateStore::publishBatteries
        ensureNotificationChannel()
        // A foreground start the framework refuses (ForegroundServiceStartNotAllowedException) throws
        // here, not at the caller's startForegroundService, so it is caught here.
        runCatching { startForeground(NOTIFICATION_ID, buildNotification(supervisor.state)) }
            .onFailure { AppLog.w(TAG, "Could not enter the foreground", it) }
        wakeListeners.register(
            getSystemService(DisplayManager::class.java),
            getSystemService(InputManager::class.java),
        )
    }

    private suspend fun displaySettleMs(connecting: Boolean): Long {
        val settings =
            withContext(Dispatchers.IO) {
                runCatching { graph.settingsRepository.getSettings() }
                    .onFailure { AppLog.w(TAG, "Could not read debounce settings", it) }
                    .getOrNull()
            }
        return if (connecting) {
            settings?.connectDebounceMs ?: DEFAULT_CONNECT_DEBOUNCE_MS
        } else {
            settings?.disconnectDebounceMs ?: DEFAULT_DISCONNECT_DEBOUNCE_MS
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
        // Started only once it is in [loop]: a first tick that finished sooner would find nothing supervising,
        // and the state it reports, which is not said again until it changes, would be lost.
        val supervising = scope.launch(Dispatchers.IO, CoroutineStart.LAZY) { superviseUntilStopped() }
        loop = supervising
        supervising.start()
        watchdog?.cancel()
        watchdog =
            scope.launch {
                watchForStalls(
                    isSupervising = { loop?.isActive == true },
                    uptimeMs = SystemClock::uptimeMillis,
                    tickStartedAtMs = { maxOf(tickStartedUptimeMs, loopStartedUptimeMs) },
                    onStalled = ::onStalled,
                    onResumed = ::onStallEnded,
                )
            }
    }

    override fun onDestroy() {
        synchronized(notifyLock) {
            destroyed = true
            // The notification goes with the service, so nothing is left reporting the problem.
            MirrorStateStore.publishProblem(null)
            MirrorStateStore.publishExtrasProblems(emptyList())
            MirrorStateStore.publishBluetoothRestartFailed(false)
        }
        wakeListeners.unregister()
        scope.cancel()
        if (::graph.isInitialized) {
            // Nobody is left to say when a controller goes.
            graph.padBatteries.listener = null
            graph.padBatteries.notLooking()
            MirrorStateStore.publishBatteries(emptyMap())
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

    internal fun onStalled(seconds: Long) {
        supervisor.reportStall()
        postNotice(
            STALL_NOTIFICATION_ID,
            getString(R.string.notification_rp6_dock_doctor_is_stuck),
            resources.getQuantityString(R.plurals.notification_a_system_call_has_not, seconds.toInt(), seconds),
        )
    }

    internal fun onStallEnded() = notificationManager.cancel(STALL_NOTIFICATION_ID)

    private fun handleSupervisorIntent(intent: Intent?) {
        if (intent?.action != InputMirrorSupervisorIntents.ACTION_SET_SESSION_CHOICE) return
        val choice = InputMirrorSupervisorIntents.sessionChoiceOf(intent) ?: return
        supervisor.requestSessionChoice(choice)
    }

    // Internal so a host test can check the wiring.
    internal inner class Environment : SupervisorEnvironment {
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

        override fun listControllers() = graph.getConnectedDevices()

        override fun runtime() = graph.runtimeRepository.getRuntime().reseated(graph.processRepository.daemonSeats())

        override fun isMirrorRunning() = graph.processRepository.isRunning()

        override fun daemonHandshake() = graph.processRepository.daemonHandshake()

        override fun appliedConfigGeneration() = graph.processRepository.appliedConfigGeneration()

        override fun isRunningBinaryCurrent() = graph.processRepository.isRunningBinaryCurrent()

        override fun tablesFor(
            devices: List<ControllerDevice>,
            sourcePath: String?,
            extras: List<ExtraPadSlot>,
        ) = graph.inputDeviceRepository.inKnownRead {
            mappingFor(devices, sourcePath) to extraMappingsFor(devices, extras)
        }

        // Keyed from the device list, because a profile belongs to the REAL controller and only the
        // list knows which real device is behind the source path — the source itself is the
        // firmware's twin, whose identity every external pad shares.
        private fun mappingFor(
            devices: List<ControllerDevice>,
            sourcePath: String?,
        ): ControllerMapping {
            if (sourcePath == null) return ControllerMapping()
            val key = devices.firstOrNull { it.path == sourcePath }?.mappingKey ?: return ControllerMapping()
            return graph.bindingsFor(key, sourcePath)
        }

        private fun extraMappingsFor(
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
            moveTo: MirrorSeats?,
        ): Boolean {
            if (moveTo == null) return graph.processRepository.applyLiveSettings(settings, mapping, extraMappings)
            if (!graph.processRepository.arrange(moveTo, settings, mapping, extraMappings)) return false
            graph.runtimeRepository.saveSeats(moveTo)
            return true
        }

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

        override fun finishPendingBluetoothEnable() {
            graph.bondedGamepadReconnecter.finishPendingEnable()
            publishBluetoothRestart()
        }

        override fun reconnectBondedPads(inUseStableIds: List<String>) {
            graph.bondedGamepadReconnecter.reconnectIfNeeded(inUseStableIds)
            publishBluetoothRestart()
        }

        private fun publishBluetoothRestart() {
            val failed = graph.bondedGamepadReconnecter.restartFailed
            synchronized(notifyLock) {
                if (!destroyed) MirrorStateStore.publishBluetoothRestartFailed(failed)
            }
        }

        override fun endDockSession(restartingOff: Boolean) {
            graph.bondedGamepadReconnecter.endDockSession()
            if (restartingOff) graph.bondedGamepadReconnecter.dismissRestartFailure()
            publishBluetoothRestart()
        }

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
            settings: MirrorSettings,
            nowMs: Long,
            superseded: () -> Boolean,
        ) {
            hooks.reconcile(sessionActive, settings, nowMs, superseded)
            val problems = hooks.currentProblems()
            synchronized(notifyLock) {
                if (!destroyed) MirrorStateStore.publishExtrasProblems(problems)
            }
        }

        override fun publish(
            docked: Boolean,
            devices: List<ControllerDevice>?,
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
                graph.padBatteries.connected(
                    devices.filterNot { it.isInternal || it.isOwnVirtualDockPad() }.mapNotNull { it.stableId },
                    // With the app off a level is not read again just for its age.
                    keepFresh = docked && graph.settingsRepository.getSettings().masterEnabled,
                )
            } else {
                graph.padBatteries.notLooking()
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

        override val padNotices =
            object : PadNotices {
                override fun players(
                    settings: MirrorSettings,
                    devices: List<ControllerDevice>,
                    playerOne: ControllerDevice?,
                    startedExtraPads: List<ExtraPadSlot>,
                ) = padPlayers(settings.controllerSlotIds, devices, playerOne, startedExtraPads, graph.padNames.all())
                    .map {
                        it.copy(
                            battery =
                                MirrorStateStore.batteries.value
                                    .ofPad(it.stableId)
                                    ?.percent,
                        )
                    }

                override fun announce(notices: List<PadAnnouncer.Notice>) {
                    // Names stay out of the log: the user may have chosen them.
                    AppLog.i(TAG, "Controller notices: ${notices.joinToString { it.logWord() }}")
                    showToast(notices.toastText(this@InputMirrorSupervisorService))
                }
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
        val padMode = if (::supervisor.isInitialized) supervisor.padMode else PadMode.Handheld
        val contentText =
            getString(
                if (waitingForService) {
                    R.string.notification_waiting_for_system_service
                } else {
                    notificationTextFor(state, padMode)
                },
            )
        val playing = if (::supervisor.isInitialized) supervisor.sessionController else null
        return statusNotification(this, contentText, playing)
    }

    companion object {
        private const val TAG = "InputMirrorSupervisor"
        private const val NOTIFICATION_ID = 1001
        private const val PACK_NOTICE_NOTIFICATION_ID = 1002
        private const val PACK_PROBLEM_NOTIFICATION_ID = 1003
        private const val STALL_NOTIFICATION_ID = 1004
        private const val SERVICE_SILENT_NOTIFICATION_ID = 1005
        const val NOTIFICATION_CHANNEL_ID = "input_mirror_supervisor"
        private const val DEFAULT_CONNECT_DEBOUNCE_MS = 300L
        private const val DEFAULT_DISCONNECT_DEBOUNCE_MS = 750L
    }
}

internal fun openAppIntent(context: Context): PendingIntent =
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
