package com.odininputmirror.ui.profile

import android.view.InputDevice
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.GamepadRole
import com.odininputmirror.domain.profile.BindingSimulator
import com.odininputmirror.domain.profile.ControllerMeaning
import com.odininputmirror.domain.profile.PadEvent
import com.odininputmirror.domain.profile.TargetRoles
import com.odininputmirror.domain.repository.PressSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** What a control does on the setup screen, by the controller's own meaning. */
enum class NavKey { UP, DOWN, LEFT, RIGHT, ACTIVATE, BACK, RESET }

/** One navigation key going down or up. */
data class NavPress(
    val key: NavKey,
    val down: Boolean,
)

/**
 * When the activity should drop what the docked controller sends Android: while the setup screen
 * navigates from the daemon's raw stream instead, and only as long as that stream keeps answering.
 *
 * A pad event Android delivers is matched by a raw line a moment before or after it. If none arrives
 * for [STALE_MS] after one that was still waiting for its line, nor for the next press, the stream has
 * broken, and the remapped events navigate again rather than leaving the screen with no way to move.
 * One press without a line proves nothing: it may be the handheld's own, which has none.
 *
 * Only the controller being mapped is dropped. Every other one moves around the screen as usual.
 */
class RawNavGate(
    private val nowMs: () -> Long = ::monotonicMs,
) {
    @Volatile
    var live: Boolean = false
        set(value) {
            field = value
            unmatchedSince = 0L
            doubtedSince = 0L
            lastRawAt = null
        }

    /** What the controller being mapped plays as. Null when that is not known, and then every pad is dropped. */
    @Volatile
    var mapped: PadMatch? = null

    @Volatile
    private var unmatchedSince = 0L

    /** When a press arrived with an earlier one still unmatched after [STALE_MS]; 0 for none. */
    @Volatile
    private var doubtedSince = 0L

    @Volatile
    private var lastRawAt: Long? = null

    fun rawSeen() {
        lastRawAt = nowMs()
        unmatchedSince = 0L
        doubtedSince = 0L
    }

    /** Whether a pad event Android delivered from [device] should be dropped. */
    fun shouldDrop(device: InputDevice?): Boolean {
        if (!isMapped(device)) return false
        val now = nowMs()
        // Its line may already have been read. By time and not one for one, since a remap or a stick
        // sends a different number of events on each side.
        if (lastRawAt?.let { now - it < MATCH_MS } == true) return true
        val since = unmatchedSince.takeIf { it != 0L } ?: now.also { unmatchedSince = it }
        if (now - since < STALE_MS) return true
        val doubted = doubtedSince.takeIf { it != 0L } ?: now.also { doubtedSince = it }
        return now - doubted < MATCH_MS
    }

    /** Whether the raw stream is to answer for [device]: an event of its that is not dropped means it has broken. */
    fun isMapped(device: InputDevice?): Boolean = live && (device == null || mapped?.matches(device) != false)

    companion object {
        private const val STALE_MS = 1_500L

        /** How far apart Android and the raw stream may deliver the same press. */
        private const val MATCH_MS = 500L

        /** The one the activity consults; the setup screen's navigator drives it. */
        val shared = RawNavGate()
    }
}

/**
 * Reads the daemon's raw stream while the setup screen can be navigated, and turns it into
 * navigation by what each control is on the controller itself, before any remap. A remap of A or
 * the D-pad being edited therefore never changes how the screen is driven.
 *
 * Only runs between capture steps: a capture closes the daemon's monitor, so [canMonitor] is checked
 * before every keep-alive to never reopen one over a step that is listening.
 */
class RawNavigator(
    private val process: PressSource,
    private val gate: RawNavGate,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val nowMs: () -> Long = ::monotonicMs,
) {
    private val _presses = MutableSharedFlow<NavPress>(extraBufferCapacity = 64)
    val presses: SharedFlow<NavPress> = _presses

    private var job: Job? = null
    private var stopped: Job? = null

    /** A monitor asked for by one [watch], until something ends it. */
    private class Monitor(
        val player: Int,
    ) {
        @Volatile
        var begun = false

        /** Ended while [watch] may still have been starting it, which then has to end it itself. */
        @Volatile
        var ended = false
    }

    private var monitor: Monitor? = null

    // The loop polls on its own thread and only notices a stop between reads. Under this lock a press
    // is either sent before the stop, which releases it, or dropped.
    private val lock = Any()
    private var navigating = false

    // Keys sent down and not yet up, so stopping can release them.
    private val held = mutableSetOf<NavKey>()

    /** Navigate Player [player]'s screen from its raw stream, read by [meaning]. */
    fun start(
        player: Int,
        canMonitor: () -> Boolean,
        playsAs: () -> PadMatch? = { null },
        meaning: suspend () -> ControllerMeaning?,
    ) {
        if (job?.isActive == true) return
        val previous = stopped
        val own = Monitor(player)
        // One left on by a stop that kept it is this one's to end now.
        own.begun = monitor?.let { it.player == player && it.begun } == true
        monitor = own
        job =
            scope.launch(ioDispatcher) {
                // It closes the gate and may end its monitor, neither of which may land after this one starts.
                previous?.join()
                watch(own, canMonitor, playsAs, meaning)
            }
    }

    /** Stop navigating from the raw stream; [endMonitor] once the screen is closing or the app is left. */
    fun stop(endMonitor: Boolean) {
        job?.cancel()
        val leaving = job ?: stopped
        stopped = leaving
        job = null
        synchronized(lock) {
            navigating = false
            gate.live = false
            held.forEach { _presses.tryEmit(NavPress(it, down = false)) }
            held.clear()
        }
        val left = monitor
        if (!endMonitor || left == null) return
        monitor = null
        left.ended = true
        stopped =
            scope.launch(ioDispatcher) {
                if (left.begun) process.endMonitor(left.player)
                leaving?.join()
            }
    }

    /** Lets presses through, unless [watching] was stopped while it got ready. */
    private fun open(watching: Job): Boolean =
        synchronized(lock) {
            navigating = watching.isActive
            gate.live = navigating
            navigating
        }

    private suspend fun watch(
        monitor: Monitor,
        canMonitor: () -> Boolean,
        playsAs: () -> PadMatch?,
        meaning: suspend () -> ControllerMeaning?,
    ) {
        val own = meaning() ?: return
        gate.mapped = playsAs()
        // The read blocks, so a stop during it is only seen here.
        currentCoroutineContext().ensureActive()
        val simulator = own.simulator()
        val roles = own.roles()
        if (!canMonitor()) return
        val started = begin(monitor)
        currentCoroutineContext().ensureActive()
        if (!started) return
        var keptAlive = nowMs()
        // Start from the end: anything already in the log was pressed before this screen could act on it.
        // Where each axis rests is still worth reading from it.
        val earlier = process.readCaptures(0L)
        var offset = earlier.offset
        val stick = StickNavigation(own)
        earlier.results.forEach(stick::note)
        if (!open(currentCoroutineContext().job)) return
        try {
            while (currentCoroutineContext().isActive) {
                if (nowMs() - keptAlive >= KEEP_ALIVE_MS && canMonitor()) {
                    begin(monitor)
                    keptAlive = nowMs()
                }
                val log = process.readCaptures(offset)
                offset = log.offset
                log.results.forEach { navigate(it, stick, simulator, roles) }
                delay(POLL_INTERVAL_MS)
            }
        } finally {
            gate.live = false
        }
    }

    // Blocks, so it can be ended meanwhile: whichever of the two lands last must leave it off.
    private fun begin(monitor: Monitor): Boolean {
        monitor.begun = true
        val started = process.beginMonitor(monitor.player)
        if (monitor.ended) process.endMonitor(monitor.player)
        return started
    }

    private fun navigate(
        result: CaptureResult,
        stick: StickNavigation,
        simulator: BindingSimulator,
        roles: TargetRoles,
    ) {
        stick.note(result)
        if (result !is CaptureResult.Raw) return
        feed(result, simulator, roles)
        stick.changes(result).forEach { emit(it) }
    }

    private fun feed(
        raw: CaptureResult.Raw,
        simulator: BindingSimulator,
        roles: TargetRoles,
    ) {
        gate.rawSeen()
        simulator
            .apply(PadEvent(raw.type, raw.code, raw.value))
            .flatMap { roles.changes(it) }
            .forEach { change ->
                val key = navKey(change.role) ?: return@forEach
                emit(NavPress(key, change.down))
            }
    }

    private fun emit(press: NavPress) =
        synchronized(lock) {
            if (navigating) {
                if (press.down) held += press.key else held -= press.key
                _presses.tryEmit(press)
            }
        }

    private companion object {
        const val POLL_INTERVAL_MS = 30L

        // Short, so a monitor another screen closed under this one comes back quickly.
        const val KEEP_ALIVE_MS = 5_000L

        // The left stick is read by [StickNavigation], which needs to know where it rests.
        fun navKey(role: GamepadRole): NavKey? =
            when (role) {
                GamepadRole.DPUP -> NavKey.UP
                GamepadRole.DPDOWN -> NavKey.DOWN
                GamepadRole.DPLEFT -> NavKey.LEFT
                GamepadRole.DPRIGHT -> NavKey.RIGHT
                GamepadRole.A -> NavKey.ACTIVATE
                GamepadRole.B -> NavKey.BACK
                GamepadRole.Y -> NavKey.RESET
                else -> null
            }
    }
}

/**
 * The left stick as navigation. The raw stream does not say how far an axis travels, so that is told
 * from where it rests: the middle of an 8, 10 or 16 bit range, or zero for a signed 16 bit one.
 */
private class StickNavigation(
    private val meaning: ControllerMeaning,
) {
    private val rest = mutableMapOf<Int, Int>()
    private val pushed = mutableMapOf<Int, NavKey>()

    fun note(result: CaptureResult) {
        if (result is CaptureResult.Rest) rest[result.code] = result.value
    }

    fun changes(raw: CaptureResult.Raw): List<NavPress> {
        if (raw.type != EV_ABS) return emptyList()
        // Without a rest there is no telling a centred stick from a pushed one.
        val base = rest[raw.code] ?: return emptyList()
        val travelled = (raw.value - base).toDouble() / travel(base)
        val was = pushed[raw.code]
        val threshold = if (was == null) ENTER else LEAVE
        val now =
            when {
                travelled >= threshold -> key(raw.code, 1)
                travelled <= -threshold -> key(raw.code, -1)
                else -> null
            }
        if (now == was) return emptyList()
        if (now == null) pushed.remove(raw.code) else pushed[raw.code] = now
        return listOfNotNull(was?.let { NavPress(it, false) }, now?.let { NavPress(it, true) })
    }

    private fun key(
        code: Int,
        sign: Int,
    ): NavKey? {
        val target = meaning.roleTargetOfAxis(code, sign) ?: return null
        return when (target.role) {
            GamepadRole.LEFTX -> if (target.direction < 0) NavKey.LEFT else NavKey.RIGHT
            GamepadRole.LEFTY -> if (target.direction < 0) NavKey.UP else NavKey.DOWN
            else -> null
        }
    }

    private fun travel(rest: Int): Int =
        when (rest) {
            in EIGHT_BIT_MIDDLE -> 127
            in TEN_BIT_MIDDLE -> 511
            else -> 32_767
        }

    private companion object {
        const val EV_ABS = 0x03
        const val ENTER = 0.6
        const val LEAVE = 0.4
        val EIGHT_BIT_MIDDLE = 96..160
        val TEN_BIT_MIDDLE = 448..576
    }
}

/** Which player's screen to navigate, and how to read that controller's own meaning. */
class NavSession(
    val player: Int,
    /** The device Android has that controller's presses from. BLOCKS on a privileged read. */
    val playsAs: () -> PadMatch?,
    val meaning: suspend () -> ControllerMeaning?,
)

/** Starts and stops [navigator] for whichever setup screen is open, as [session] says. */
class SetupNavigation(
    private val navigator: RawNavigator,
    private val canMonitor: () -> Boolean,
    /** Undocked there is no raw stream: the pad's own events are let through instead. */
    private val onUndocked: (Boolean) -> Unit = {},
    private val session: () -> NavSession?,
) {
    private var navigable = false

    fun navigable(on: Boolean) {
        navigable = on
        onUndocked(on)
        val current = session()
        if (!on || current == null) {
            navigator.stop(endMonitor = false)
            return
        }
        navigator.start(current.player, canMonitor, current.playsAs, current.meaning)
    }

    /** Read the controller's meaning again, after a profile or remap reset changed it. */
    fun refresh() {
        if (!navigable) return
        navigator.stop(endMonitor = false)
        navigable(true)
    }

    /** The screen is closing or the app was left: stop, and drop the monitor this started. */
    fun close() {
        navigable = false
        navigator.stop(endMonitor = true)
    }
}
