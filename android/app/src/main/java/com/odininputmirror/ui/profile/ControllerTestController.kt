package com.odininputmirror.ui.profile

import com.odininputmirror.data.AppLog
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControlKind
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.model.MappingSlot
import com.odininputmirror.domain.model.SlotIcon
import com.odininputmirror.domain.model.mappingSlots
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.FaceLink
import com.odininputmirror.domain.profile.ForwardedTracker
import com.odininputmirror.domain.profile.RoleTarget
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.PressSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    /** Select and Start were held together long enough: the screen should stop testing. */
    val exitRequested: Boolean = false,
    /** What the pad's profile says each of its inputs is, when it has one. */
    val meaning: ControllerMeaning? = null,
) {
    /** The pad's controls have been read, or reading them has failed. */
    val hasBeenRead: Boolean get() = slots.isNotEmpty() || blocker != null
}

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
    private val nowMs: () -> Long = ::monotonicMs,
    private val meaningFor: (MappingKey, String, Int) -> ControllerMeaning? = { _, _, _ -> null },
) {
    private val _state = MutableStateFlow(TestUiState())
    val state: StateFlow<TestUiState> = _state.asStateFlow()

    private val _exitHold = MutableStateFlow(0f)

    /**
     * How far through the Select + Start hold that ends testing the user is, 0 to 1. Apart from [state],
     * which the whole setup screen reads: this changes twenty times a second and only moves one bar.
     */
    val exitHold: StateFlow<Float> = _exitHold.asStateFlow()

    // Written on [mainDispatcher] (the thread that pauses and closes) and read from there.
    // Volatile covers a reader that has not yet hopped to that dispatcher.
    @Volatile
    private var poller: Job? = null

    // The slot read [open] started, so closing before it ends leaves nothing behind.
    private var loader: Job? = null

    @Volatile
    private var restsAtZero = false

    @Volatile
    private var faceLink = FaceLink.NONE

    @Volatile
    private var meaning: ControllerMeaning? = null

    private var meaningKey: MappingKey? = null
    private var meaningSource: String? = null

    /**
     * The setup screen's face names. A press lights the button that was pressed, named the way that
     * screen names it. The tile says what the press does.
     */
    fun follow(link: FaceLink) {
        faceLink = link
    }

    /** Load slots for [controllerName]. The monitor stays off until [resume]. */
    fun open(
        controllerName: String,
        player: Int = 1,
        /** Ask the daemon once whether it is forwarding, so the screen knows before anything lights. */
        probe: Boolean = false,
        key: MappingKey? = null,
        sourcePath: String? = null,
        /** The values come from Android, which centres every axis on zero. */
        axesRestAtZero: Boolean = false,
        /** Known not to be forwarding this player, so nothing is asked and nothing can light. */
        unforwarded: Boolean = false,
    ) {
        if (_state.value.open) return
        meaningKey = key
        meaningSource = sourcePath
        restsAtZero = axesRestAtZero
        poller?.cancel()
        poller = null
        loader?.cancel()
        loader =
            scope.launch(ioDispatcher) {
                val started = nowMs()
                val traits = if (player > 1) devices.dockPadTraits() else devices.targetTraits()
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
                val forwarding =
                    !unforwarded &&
                        (!probe || process.beginMonitor(player).also { if (it) process.endMonitor(player) })
                AppLog.i(TAG, "Test for player $player: traits ${traitsAt - started}ms, probe ${nowMs() - traitsAt}ms")
                // Published on the thread close() uses, so a cancelled load never reopens the screen.
                withContext(mainDispatcher) {
                    _state.value =
                        TestUiState(
                            open = true,
                            controllerName = controllerName,
                            player = player,
                            slots = slots,
                            blocker = if (forwarding) null else MappingBlocker.TestNeedsForwarding,
                            meaning = meaning,
                        )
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
        job?.cancelAndJoin()
        val player = _state.value.player
        withContext(ioDispatcher) {
            process.endMonitor(player)
            process.clearCaptures()
        }
        withContext(mainDispatcher) {
            _exitHold.value = 0f
            _state.update { it.copy(lit = emptySet(), exitRequested = false) }
        }
    }

    /** Light controls again after [pause], or after [open] has loaded slots. */
    fun resume() {
        val current = _state.value
        if (!current.open || current.slots.isEmpty() || poller?.isActive == true) return
        _exitHold.value = 0f
        _state.update { it.copy(blocker = null, exitRequested = false) }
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
        val held = RawHold(restsAtZero)
        val exit = ExitChord(slots)
        process.clearCaptures()
        var offset = 0L
        var lastKeepAlive: Long? = null
        try {
            while (currentCoroutineContext().isActive && _state.value.open) {
                val now = nowMs()
                val due = lastKeepAlive.let { it == null || now - it >= KEEP_ALIVE_MS }
                if (due && !process.beginMonitor(player)) {
                    showMonitorLost()
                    return
                }
                if (due) lastKeepAlive = now
                val log = process.readCaptures(offset)
                offset = log.offset
                if (log.results.isNotEmpty()) {
                    val lit = litAfter(log.results, tracker, held, exit, now, slots, faceLink, meaning)
                    withContext(mainDispatcher) { _state.update { it.copy(lit = lit) } }
                }
                val exitHold = exit.downAt?.let { ((now - it).toFloat() / EXIT_HOLD_MS).coerceIn(0f, 1f) } ?: 0f
                if (exitHold != _exitHold.value) {
                    withContext(mainDispatcher) {
                        _exitHold.value = exitHold
                        _state.update { it.copy(exitRequested = exitHold >= 1f) }
                    }
                }
                delay(POLL_INTERVAL_MS)
            }
        } finally {
            process.endMonitor(player)
            process.clearCaptures()
        }
    }

    private suspend fun showMonitorLost() =
        withContext(mainDispatcher) {
            _exitHold.value = 0f
            _state.update { it.copy(blocker = MappingBlocker.TestNeedsForwarding, lit = emptySet()) }
        }

    fun say(message: String) = _state.update { it.copy(message = message) }

    fun close() {
        val player = _state.value.player
        faceLink = FaceLink.NONE
        meaning = null
        meaningKey = null
        meaningSource = null
        loader?.cancel()
        loader = null
        _state.value = TestUiState()
        _exitHold.value = 0f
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
    results.forEach { result ->
        when (result) {
            is CaptureResult.Rest -> held.restsAt(result.code, result.value)
            is CaptureResult.Raw -> held.feed(result, link, meaning)
            else -> Unit
        }
    }
    exit.feed(results, link, meaning, now)
    if (held.sawRaw) return held.lit(slots, link)
    return tracker.lit().map { it.onScreen(link) }.toSet()
}

private fun SlotIcon.onScreen(link: FaceLink): SlotIcon {
    if (this !in FACE_ICONS) return this
    return faceIcon(link.screenOf(role))
}

/** Controls held on the pad, as the role each press is before the user's remaps. */
private class RawHold(
    private val restsAtZero: Boolean,
) {
    var sawRaw = false
        private set
    private val keys = mutableMapOf<Int, RoleTarget>()
    private val axes = mutableMapOf<Int, RoleTarget>()
    private val rest = mutableMapOf<Int, Int>()
    private val widest = mutableMapOf<Int, Int>()

    /** Where the daemon read the axis at rest, which wins over anything inferred from its events. */
    fun restsAt(
        code: Int,
        value: Int,
    ) {
        rest[code] = value
    }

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
        val oneWay = raw.code in HAT_CODES || isTrigger(raw.code, meaning)
        // The daemon reports a stick's rest; without that the first value seen stands in for it.
        val base = rest.getOrPut(raw.code) { if (restsAtZero || oneWay) 0 else raw.value }
        val delta = raw.value - base
        val reach = maxOf(widest[raw.code] ?: 0, kotlin.math.abs(raw.value), kotlin.math.abs(base))
        widest[raw.code] = reach
        // Jitter scales with the axis: a wide one moves by more than a narrow one's whole step at rest.
        val move = if (reach > NARROW_REACH) WIDE_MOVE else AXIS_MOVE
        if (!oneWay && kotlin.math.abs(delta) < move) {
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

    // Z and RZ are the triggers on a pad that reports its right stick as RX and RY.
    private fun isTrigger(
        code: Int,
        meaning: ControllerMeaning?,
    ): Boolean =
        code in TRIGGER_AXES ||
            (code in Z_AXES && meaning?.sourceAxes?.containsAll(RIGHT_STICK_AXES) == true)

    private companion object {
        const val EV_ABS = 0x03
        const val AXIS_MOVE = 8
        const val NARROW_REACH = 1_023
        const val WIDE_MOVE = 4_096
        val Z_AXES = setOf(0x02, 0x05)
        val RIGHT_STICK_AXES = setOf(0x03, 0x04)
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
    if (sign == null) {
        screenButtonTarget(code, meaning, link)?.let { return it }
    }
    val played =
        if (sign == null) {
            meaning?.roleTargetOfButton(code)
        } else {
            meaning?.roleTargetOfAxis(code, sign)
        } ?: standardTarget(code, sign) ?: sign?.let { hidRightStick(code, it) }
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

// A HID pad's right stick is Z and RZ, used only when nothing better says what they are.
private fun hidRightStick(
    code: Int,
    sign: Int,
): RoleTarget? =
    when (code) {
        0x02 -> RoleTarget(GamepadRole.RIGHTX, sign)
        0x05 -> RoleTarget(GamepadRole.RIGHTY, sign)
        else -> null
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

/**
 * Select and Start held together: the controller's own two buttons, or whatever the console receives as
 * those two, so a remap of either cannot take away the way out. Each pair is counted apart, since with
 * the two swapped one button alone is one of each.
 */
private class ExitChord(
    slots: List<MappingSlot>,
) {
    private val codes =
        EXIT_ROLES
            .mapNotNull { role ->
                slots
                    .firstOrNull { it.role == role }
                    ?.target
                    ?.takeIf { it.kind == ControlKind.BUTTON }
                    ?.code
            }.takeIf { it.size == EXIT_ROLES.size }
            .orEmpty()
    private val received = mutableSetOf<Int>()
    private val pressed = mutableMapOf<Int, GamepadRole>()

    /** When both went down, while both are still held. */
    var downAt: Long? = null
        private set

    fun feed(
        results: List<CaptureResult>,
        link: FaceLink,
        meaning: ControllerMeaning?,
        now: Long,
    ) {
        results.forEach { note(it, link, meaning) }
        val both =
            (codes.isNotEmpty() && received.containsAll(codes)) || pressed.values.containsAll(EXIT_ROLES)
        downAt = if (both) downAt ?: now else null
    }

    private fun note(
        result: CaptureResult,
        link: FaceLink,
        meaning: ControllerMeaning?,
    ) {
        when {
            result is CaptureResult.Forwarded && result.type == EV_KEY && result.code in codes ->
                if (result.value != 0) received += result.code else received -= result.code
            result is CaptureResult.Raw && result.type == EV_KEY ->
                if (result.value == 0) {
                    pressed.remove(result.code)
                } else {
                    rawTarget(result.code, null, link, meaning)?.let { pressed[result.code] = it.role }
                }
        }
    }

    private companion object {
        val EXIT_ROLES = listOf(GamepadRole.BACK, GamepadRole.START)
    }
}
