package com.odininputmirror.ui.profile

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControlKind
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingSlot
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.ForwardedTracker
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.PressSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

data class TestUiState(
    val open: Boolean = false,
    val controllerName: String = "",
    /** 1 for Player 1, 2–4 for a Dock Pad. */
    val player: Int = 1,
    val slots: List<MappingSlot> = emptyList(),
    val lit: Set<SlotIcon> = emptySet(),
    val blocker: MappingBlocker? = null,
    /** A one-line result of the last copy/paste, shown under the controls. */
    val message: String? = null,
    /** How far through the Select + Start hold that ends testing the user is, 0 to 1. */
    val exitHold: Float = 0f,
    /** Select and Start were held together long enough: the screen should stop testing. */
    val exitRequested: Boolean = false,
)

/**
 * The live test view: what the internal pad RECEIVES, lit up as it arrives.
 * [open] only loads slots; [resume] starts the daemon monitor; [pause]/[close] stop it.
 */
class ControllerTestController(
    private val devices: InputDeviceRepository,
    private val process: PressSource,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val _state = MutableStateFlow(TestUiState())
    val state: StateFlow<TestUiState> = _state.asStateFlow()

    // Written on [mainDispatcher] (the thread that pauses and closes) and read from there.
    // Volatile covers a reader that has not yet hopped to that dispatcher.
    @Volatile
    private var poller: Job? = null

    /**
     * Load slots for [controllerName]. Monitor stays off unless [startMonitor] is true (setup screen);
     * tests leave it false and call [resume] explicitly.
     */
    fun open(
        controllerName: String,
        startMonitor: Boolean = false,
        player: Int = 1,
        /** Ask the daemon once whether it is forwarding, so the screen knows before anything lights. */
        probe: Boolean = false,
    ) {
        if (_state.value.open) return
        poller?.cancel()
        poller = null
        scope.launch(ioDispatcher) {
            val started = nowMs()
            val traits = if (player > 1) DOCK_PAD_TRAITS else devices.targetTraits()
            val traitsAt = nowMs()
            if (traits == null) {
                withContext(mainDispatcher) {
                    _state.value =
                        TestUiState(
                            open = true,
                            controllerName = controllerName,
                            player = player,
                            blocker = MappingBlocker.BuiltInUnreadable,
                        )
                }
                return@launch
            }
            val slots = mappingSlots(traits)
            val forwarding = !probe || process.beginMonitor(player).also { if (it) process.endMonitor(player) }
            AppLog.i(TAG, "Test for player $player: traits ${traitsAt - started}ms, probe ${nowMs() - traitsAt}ms")
            // State and the job are published together on the thread that pause() and close() use,
            // so a pause cannot observe "open" and then miss the job that is about to start.
            withContext(mainDispatcher) {
                _state.value =
                    TestUiState(
                        open = true,
                        controllerName = controllerName,
                        player = player,
                        slots = slots,
                        blocker = if (forwarding) null else MappingBlocker.TestNeedsForwarding,
                    )
                if (startMonitor) {
                    poller = scope.launch(ioDispatcher) { watch(slots, player) }
                }
            }
        }
    }

    /**
     * Stop lighting controls and drop the daemon's monitor, returning once it is dropped, so a
     * capture can start without the two fighting over the log.
     */
    suspend fun pause() {
        val job =
            withContext(mainDispatcher) {
                poller.also { poller = null }
            }
        // Cancel, then yield until the watch loop has left. Joining on the same dispatcher the
        // watch uses (a test dispatcher, or a caller already on it) never runs the cancellation.
        job?.cancel()
        while (job != null && job.isActive) {
            yield()
        }
        val player = _state.value.player
        withContext(ioDispatcher) {
            process.endMonitor(player)
            process.clearCaptures()
        }
        withContext(mainDispatcher) {
            _state.update { it.copy(lit = emptySet(), exitHold = 0f, exitRequested = false) }
        }
    }

    /** Light controls again after [pause], or after [open] has loaded slots. */
    fun resume() {
        val current = _state.value
        if (!current.open || current.slots.isEmpty() || poller?.isActive == true) return
        _state.update { it.copy(blocker = null, exitHold = 0f, exitRequested = false) }
        poller = scope.launch(ioDispatcher) { watch(current.slots, current.player) }
    }

    private suspend fun watch(
        slots: List<MappingSlot>,
        player: Int = _state.value.player,
    ) {
        val tracker = ForwardedTracker(slots)
        val exit = ExitChord(slots)
        process.clearCaptures()
        var offset = 0L
        var lastKeepAlive: Long? = null
        try {
            while (currentCoroutineContext().isActive && _state.value.open) {
                val now = nowMs()
                if (lastKeepAlive.let { it == null || now - it >= KEEP_ALIVE_MS }) {
                    if (!process.beginMonitor(player)) {
                        withContext(
                            mainDispatcher,
                        ) { _state.update { it.copy(blocker = MappingBlocker.TestNeedsForwarding) } }
                        return
                    }
                    lastKeepAlive = now
                }
                val log = process.readCaptures(offset)
                offset = log.offset
                if (log.results.isNotEmpty()) {
                    val forwarded = log.results.filterIsInstance<CaptureResult.Forwarded>()
                    forwarded.forEach { tracker.feed(it.type, it.code, it.value) }
                    exit.feed(forwarded, now)
                    val lit = tracker.lit()
                    withContext(mainDispatcher) { _state.update { it.copy(lit = lit) } }
                }
                val held = exit.downAt?.let { ((now - it).toFloat() / EXIT_HOLD_MS).coerceIn(0f, 1f) } ?: 0f
                if (held != _state.value.exitHold) {
                    withContext(
                        mainDispatcher,
                    ) { _state.update { it.copy(exitHold = held, exitRequested = held >= 1f) } }
                }
                delay(POLL_INTERVAL_MS)
            }
        } finally {
            process.endMonitor(player)
            process.clearCaptures()
        }
    }

    fun say(message: String) = _state.update { it.copy(message = message) }

    fun close() {
        val player = _state.value.player
        _state.value = TestUiState()
        val job = poller
        poller = null
        job?.cancel()
        scope.launch(ioDispatcher) {
            process.endMonitor(player)
            process.clearCaptures()
        }
    }

    private companion object {
        const val TAG = "ControllerTest"
        const val POLL_INTERVAL_MS = 50L
        const val KEEP_ALIVE_MS = 10_000L
        const val EXIT_HOLD_MS = 500L
    }
}

/** Select and Start held together, by what the console receives: both, so either alone can still be tried. */
private class ExitChord(
    slots: List<MappingSlot>,
) {
    private val keys =
        listOf(GamepadRole.BACK, GamepadRole.START)
            .mapNotNull { role ->
                slots
                    .firstOrNull { it.role == role }
                    ?.target
                    ?.takeIf { it.kind == ControlKind.BUTTON }
                    ?.code
            }.takeIf { it.size == 2 }
            .orEmpty()
    private val held = mutableSetOf<Int>()

    /** When both went down, while both are still held. */
    var downAt: Long? = null
        private set

    fun feed(
        forwarded: List<CaptureResult.Forwarded>,
        now: Long,
    ) {
        for (event in forwarded) {
            if (event.type != EV_KEY || event.code !in keys) continue
            if (event.value != 0) held += event.code else held -= event.code
        }
        downAt = if (keys.isNotEmpty() && held.containsAll(keys)) downAt ?: now else null
    }

    private companion object {
        const val EV_KEY = 0x01
    }
}
