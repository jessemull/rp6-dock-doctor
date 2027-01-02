package com.odininputmirror

import androidx.annotation.StringRes
import com.odininputmirror.data.PadBattery
import com.odininputmirror.data.pack.DockPadHookOrchestrator.PackProblem
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.MirrorStatus
import com.odininputmirror.domain.usecase.UndoSystemChanges
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Single source of truth for the mirror snapshot, shared process-wide between the background
 * supervisor and the UI.
 *
 * The supervisor already polls the (privileged) PServer service every tick to drive the mirror;
 * it publishes what it finds here so the UI can simply observe it instead of running its own
 * parallel poll loop. That halves the redundant PServer traffic and keeps both views consistent.
 */
object MirrorStateStore {
    data class Snapshot(
        val devices: List<ControllerDevice>,
        val status: MirrorStatus,
    )

    private val _snapshot = MutableStateFlow<Snapshot?>(null)
    val snapshot: StateFlow<Snapshot?> = _snapshot.asStateFlow()

    /** [devices] is null when nobody looked: the last ones known stay. */
    fun publish(
        devices: List<ControllerDevice>?,
        status: MirrorStatus,
    ) {
        _snapshot.value = Snapshot(devices ?: _snapshot.value?.devices.orEmpty(), status)
        _published.update { it + 1 }
    }

    private val _published = MutableStateFlow(0L)

    /** Counts what [publish] was given: one that changed nothing is not seen on [snapshot]. */
    val published: StateFlow<Long> = _published.asStateFlow()

    private val _undoReport = MutableStateFlow<UndoSystemChanges.Report?>(null)

    /** A Turn Off that did not finish, until dismissed: it can end after its screen has closed. */
    val undoReport: StateFlow<UndoSystemChanges.Report?> = _undoReport.asStateFlow()

    fun publishUndoReport(report: UndoSystemChanges.Report?) {
        _undoReport.value = report
    }

    private val _problem = MutableStateFlow<Int?>(null)

    /**
     * The notification's words while it reports a problem, so the Dock tab and the tile report it
     * too; null otherwise. Kept apart from [snapshot]: a tick that fails publishes none.
     */
    val problem: StateFlow<Int?> = _problem.asStateFlow()

    fun publishProblem(
        @StringRes text: Int?,
    ) {
        _problem.value = text
    }

    private val _extrasProblems = MutableStateFlow<List<PackProblem>>(emptyList())

    /** What is wrong with the extras now, for the Extras tab: a notification can be missed or off. */
    val extrasProblems: StateFlow<List<PackProblem>> = _extrasProblems.asStateFlow()

    fun publishExtrasProblems(problems: List<PackProblem>) {
        _extrasProblems.value = problems
    }

    private val _bluetoothRestartFailed = MutableStateFlow(false)

    /** The app restarted Bluetooth to bring a dropped pad back, and that did not finish. */
    val bluetoothRestartFailed: StateFlow<Boolean> = _bluetoothRestartFailed.asStateFlow()

    fun publishBluetoothRestartFailed(failed: Boolean) {
        _bluetoothRestartFailed.value = failed
    }

    private val _batteries = MutableStateFlow<Map<String, PadBattery>>(emptyMap())

    /**
     * The batteries of the connected controllers, by stable id: with no level for one that reports none,
     * and absent until it has been asked.
     */
    val batteries: StateFlow<Map<String, PadBattery>> = _batteries.asStateFlow()

    fun publishBatteries(batteries: Map<String, PadBattery>) {
        _batteries.value = batteries
    }

    // Whether the UI is currently on-screen. The supervisor skips its one privileged PServer call
    // per tick (the controller enumeration) when undocked AND the UI is hidden, since nobody reads
    // the device list then and the undocked auto-mirror decision ignores it — so a pocketed handheld
    // stops spawning a pserver subprocess every idle tick.
    @Volatile
    var uiVisible: Boolean = false
        private set

    // Conflated: a wake that arrives mid-tick is kept for the next wait instead of being lost, and
    // any number of them collapse into one.
    private val wakeups = Channel<Unit>(Channel.CONFLATED)

    /**
     * Called from the Activity lifecycle. A hidden→visible flip wakes the supervisor so the device
     * list refreshes immediately instead of waiting out the current idle interval; [wake] is false when
     * something else is about to wake it.
     */
    fun setUiVisible(
        visible: Boolean,
        wake: Boolean = true,
    ) {
        val wasVisible = synchronized(this) { uiVisible.also { uiVisible = visible } }
        if (visible && !wasVisible) {
            justShown.set(true)
            if (wake) wake()
        }
    }

    // Set when showing the app woke the supervisor, until the resume that follows.
    private val justShown = AtomicBoolean(false)

    /** Wakes the supervisor for a resume that did not follow [setUiVisible], such as from a dialog. */
    fun wakeUnlessJustShown() {
        if (!justShown.getAndSet(false)) wake()
    }

    /**
     * Cut the supervisor's current sleep short so it runs its next tick now.
     *
     * Called when the system tells us something the supervisor acts on has changed — a display
     * docked or undocked, a controller connected or disconnected — so the mirror reacts in a tick
     * instead of waiting out an idle interval of several seconds.
     */
    fun wake() {
        wakeups.trySend(Unit)
    }

    /** The supervisor sleeps here between ticks, for at most [maxSleepMs] or until [wake]. */
    suspend fun awaitNextTick(maxSleepMs: Long) {
        withTimeoutOrNull(maxSleepMs) { wakeups.receive() }
    }
}
