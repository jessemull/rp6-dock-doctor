package com.odininputmirror.ui.profile

import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.MappingSlot
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.ForwardedTracker
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.MirrorProcessRepository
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
)

/**
 * The live test view: what the internal pad RECEIVES, lit up as it arrives.
 * [open] only loads slots; [resume] starts the daemon monitor; [pause]/[close] stop it.
 */
class ControllerTestController(
    private val devices: InputDeviceRepository,
    private val process: MirrorProcessRepository,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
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
    ) {
        if (_state.value.open) return
        poller?.cancel()
        poller = null
        scope.launch(ioDispatcher) {
            val traits = if (player > 1) DOCK_PAD_TRAITS else devices.targetTraits()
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
            // State and the job are published together on the thread that pause() and close() use,
            // so a pause cannot observe "open" and then miss the job that is about to start.
            withContext(mainDispatcher) {
                _state.value = TestUiState(open = true, controllerName = controllerName, player = player, slots = slots)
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
            _state.update { it.copy(lit = emptySet()) }
        }
    }

    /** Light controls again after [pause], or after [open] has loaded slots. */
    fun resume() {
        val current = _state.value
        if (!current.open || current.slots.isEmpty() || poller?.isActive == true) return
        _state.update { it.copy(blocker = null) }
        poller = scope.launch(ioDispatcher) { watch(current.slots, current.player) }
    }

    private suspend fun watch(
        slots: List<MappingSlot>,
        player: Int = _state.value.player,
    ) {
        val tracker = ForwardedTracker(slots)
        process.clearCaptures()
        var offset = 0L
        var lastKeepAlive = 0L
        try {
            while (currentCoroutineContext().isActive && _state.value.open) {
                val now = System.currentTimeMillis()
                if (now - lastKeepAlive >= KEEP_ALIVE_MS) {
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
                    log.results.filterIsInstance<CaptureResult.Forwarded>().forEach {
                        tracker.feed(
                            it.type,
                            it.code,
                            it.value,
                        )
                    }
                    val lit = tracker.lit()
                    withContext(mainDispatcher) { _state.update { it.copy(lit = lit) } }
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
        const val POLL_INTERVAL_MS = 50L
        const val KEEP_ALIVE_MS = 10_000L
    }
}
