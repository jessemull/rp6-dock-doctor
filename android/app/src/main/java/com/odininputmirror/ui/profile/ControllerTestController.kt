package com.odininputmirror.ui.profile

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControlKind
import com.odininputmirror.domain.model.DOCK_PAD_TRAITS
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.MappingSlot
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.ForwardedTracker
import com.odininputmirror.domain.profile.Remaps
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.profile.faceScreenRole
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
 * The live test view: the button held on the pad, lit as it arrives.
 * [open] only loads slots; [resume] starts the daemon monitor; [pause]/[close] stop it.
 */
class ControllerTestController(
    private val devices: InputDeviceRepository,
    private val process: PressSource,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val meaningFor: (MappingKey, String, Int) -> ControllerMeaning? = { _, _, _ -> null },
) {
    private val _state = MutableStateFlow(TestUiState())
    val state: StateFlow<TestUiState> = _state.asStateFlow()

    // Written on [mainDispatcher] (the thread that pauses and closes) and read from there.
    // Volatile covers a reader that has not yet hopped to that dispatcher.
    @Volatile
    private var poller: Job? = null

    @Volatile
    private var faceLink = FaceLink.NONE

    @Volatile
    private var meaning: ControllerMeaning? = null

    private var meaningKey: MappingKey? = null
    private var meaningSource: String? = null

    /**
     * The setup screen's face names and remaps. A press lights the button that was pressed, named
     * the way that screen names it. The tile says what the press does.
     */
    fun follow(
        link: FaceLink,
        @Suppress("UNUSED_PARAMETER") remaps: Remaps = Remaps(),
    ) {
        faceLink = link
    }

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
        key: MappingKey? = null,
        sourcePath: String? = null,
    ) {
        if (_state.value.open) return
        meaningKey = key
        meaningSource = sourcePath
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
            meaning = key?.let { sourcePath?.let { source -> meaningFor(it, source, player) } }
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
        poller =
            scope.launch(ioDispatcher) {
                val key = meaningKey
                val source = meaningSource
                if (key != null && source != null) meaning = meaningFor(key, source, current.player)
                watch(current.slots, current.player)
            }
    }

    private suspend fun watch(
        slots: List<MappingSlot>,
        player: Int = _state.value.player,
    ) {
        val tracker = ForwardedTracker(slots)
        val held = RawHold()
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
                    val lit = litAfter(log.results, tracker, held, exit, now, slots, faceLink, meaning)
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
        faceLink = FaceLink.NONE
        meaning = null
        meaningKey = null
        meaningSource = null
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

/**
 * Light the button each held press came from. Forwarded events are the fallback only when the
 * monitor sent no source event, which the unit tests do.
 */
private fun litAfter(
    results: List<CaptureResult>,
    tracker: ForwardedTracker,
    held: RawHold,
    exit: ExitChord,
    now: Long,
    slots: List<MappingSlot>,
    link: FaceLink,
    meaning: ControllerMeaning?,
): Set<SlotIcon> {
    val forwarded = results.filterIsInstance<CaptureResult.Forwarded>()
    forwarded.forEach { tracker.feed(it.type, it.code, it.value) }
    results.filterIsInstance<CaptureResult.Raw>().forEach { raw -> held.feed(raw, link, meaning) }
    exit.feed(forwarded, now)
    if (held.sawRaw) return held.lit(slots, link)
    return tracker.lit().map { it.onScreen(link) }.toSet()
}

private fun SlotIcon.onScreen(link: FaceLink): SlotIcon {
    if (this !in FACE_ICONS) return this
    return faceIcon(link.screenOf(role))
}

/** Controls held on the pad, as the role each press is before the user's remaps. */
private class RawHold {
    var sawRaw = false
        private set
    private val keys = mutableMapOf<Int, RoleTarget>()
    private val axes = mutableMapOf<Int, RoleTarget>()
    private val rest = mutableMapOf<Int, Int>()

    fun feed(
        raw: CaptureResult.Raw,
        link: FaceLink,
        meaning: ControllerMeaning?,
    ) {
        sawRaw = true
        when (raw.type) {
            EV_KEY -> {
                val source = rawTarget(raw.code, null, link, meaning) ?: return
                if (raw.value != 0) keys[raw.code] = source else keys.remove(raw.code)
            }
            EV_ABS -> holdAxis(raw, link, meaning)
        }
    }

    fun lit(
        slots: List<MappingSlot>,
        link: FaceLink,
    ): Set<SlotIcon> {
        val screen = slots.map { it.namedOnScreen(link) }
        return (keys.values + axes.values).mapNotNull { source -> iconOf(source, screen) }.toSet()
    }

    private fun holdAxis(
        raw: CaptureResult.Raw,
        link: FaceLink,
        meaning: ControllerMeaning?,
    ) {
        val base = rest.getOrPut(raw.code) { if (raw.code in HAT_CODES || raw.code in TRIGGER_AXES) 0 else raw.value }
        val delta = raw.value - base
        if (raw.code !in HAT_CODES && raw.code !in TRIGGER_AXES && kotlin.math.abs(delta) < AXIS_MOVE) {
            axes.remove(raw.code)
            return
        }
        if (delta == 0) {
            axes.remove(raw.code)
            return
        }
        val source = rawTarget(raw.code, if (delta < 0) -1 else 1, link, meaning) ?: return
        axes[raw.code] = source
    }

    private companion object {
        const val EV_ABS = 0x03
        const val AXIS_MOVE = 8
        val HAT_CODES = 0x10..0x17
        val TRIGGER_AXES = setOf(0x09, 0x0a)
    }
}

/** The role a source event is on the setup screen, before remaps. */
private fun rawTarget(
    code: Int,
    sign: Int?,
    link: FaceLink,
    meaning: ControllerMeaning?,
): RoleTarget? {
    if (sign == null) faceScreenRole(code)?.let { return RoleTarget(it) }
    val played =
        if (sign == null) {
            meaning?.roleTargetOfButton(code)
        } else {
            meaning?.roleTargetOfAxis(code, sign)
        } ?: standardTarget(code, sign)
    return played?.let(link::screenOf)
}

/** The control named by [target] on the setup screen. [screen] is already named for that screen. */
private fun iconOf(
    target: RoleTarget,
    screen: List<MappingSlot>,
): SlotIcon? {
    val direction = if (target.role.isStick) target.direction else 0
    return screen
        .firstOrNull {
            it.role == target.role && (direction == 0 || it.roleDirection == direction)
        }?.icon
}

private fun standardTarget(
    code: Int,
    sign: Int?,
): RoleTarget? {
    if (sign == null) {
        val role =
            when (code) {
                0x136 -> GamepadRole.LEFTSHOULDER
                0x137 -> GamepadRole.RIGHTSHOULDER
                0x138 -> GamepadRole.LEFTTRIGGER
                0x139 -> GamepadRole.RIGHTTRIGGER
                0x13a -> GamepadRole.BACK
                0x13b -> GamepadRole.START
                0x13d -> GamepadRole.LEFTSTICK
                0x13e -> GamepadRole.RIGHTSTICK
                0x220 -> GamepadRole.DPUP
                0x221 -> GamepadRole.DPDOWN
                0x222 -> GamepadRole.DPLEFT
                0x223 -> GamepadRole.DPRIGHT
                else -> return null
            }
        return RoleTarget(role)
    }
    val role =
        when (code) {
            0x00 -> GamepadRole.LEFTX
            0x01 -> GamepadRole.LEFTY
            0x02 -> GamepadRole.RIGHTX
            0x03 -> GamepadRole.RIGHTX
            0x04 -> GamepadRole.RIGHTY
            0x05 -> GamepadRole.RIGHTY
            0x09 -> GamepadRole.RIGHTTRIGGER
            0x0a -> GamepadRole.LEFTTRIGGER
            0x10 -> if (sign < 0) GamepadRole.DPLEFT else GamepadRole.DPRIGHT
            0x11 -> if (sign < 0) GamepadRole.DPUP else GamepadRole.DPDOWN
            else -> return null
        }
    return RoleTarget(role, if (role.isStick) sign else 0)
}

private const val EV_KEY = 0x01
private val FACE_ICONS = setOf(SlotIcon.A, SlotIcon.B, SlotIcon.X, SlotIcon.Y)

private fun faceIcon(role: GamepadRole): SlotIcon =
    when (role) {
        GamepadRole.B -> SlotIcon.B
        GamepadRole.X -> SlotIcon.X
        GamepadRole.Y -> SlotIcon.Y
        else -> SlotIcon.A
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
