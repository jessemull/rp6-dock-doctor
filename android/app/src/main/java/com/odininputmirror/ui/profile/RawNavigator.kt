package com.odininputmirror.ui.profile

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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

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
 * A pad event Android delivers is always matched by a raw line a moment later. If none arrives for
 * [STALE_MS] after one was dropped, the stream has broken, and the remapped events navigate again
 * rather than leaving the screen with no way to move.
 */
class RawNavGate(
    private val nowMs: () -> Long = ::monotonicMs,
) {
    @Volatile
    var live: Boolean = false
        set(value) {
            field = value
            unmatchedSince = 0L
        }

    @Volatile
    private var unmatchedSince = 0L

    fun rawSeen() {
        unmatchedSince = 0L
    }

    /** Whether a pad event Android delivered should be dropped. */
    fun shouldDrop(): Boolean {
        if (!live) return false
        val now = nowMs()
        val since = unmatchedSince.takeIf { it != 0L } ?: now.also { unmatchedSince = it }
        return now - since < STALE_MS
    }

    companion object {
        private const val STALE_MS = 1_500L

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
    private var monitoredPlayer: Int? = null

    // Keys sent down and not yet up, so stopping can release them.
    private val held: MutableSet<NavKey> = ConcurrentHashMap.newKeySet()

    /** Navigate Player [player]'s screen from its raw stream, read by [meaning]. */
    fun start(
        player: Int,
        canMonitor: () -> Boolean,
        meaning: suspend () -> ControllerMeaning?,
    ) {
        if (job?.isActive == true) return
        val previous = stopped
        job =
            scope.launch(ioDispatcher) {
                // Its last act closes the gate, which must not land after this one opens it.
                previous?.join()
                watch(player, canMonitor, meaning)
            }
    }

    /** Stop navigating from the raw stream; [endMonitor] once the screen is closing. */
    fun stop(endMonitor: Boolean) {
        job?.cancel()
        stopped = job ?: stopped
        job = null
        gate.live = false
        held.toList().forEach { key ->
            held -= key
            _presses.tryEmit(NavPress(key, down = false))
        }
        val player = monitoredPlayer
        if (endMonitor && player != null) {
            monitoredPlayer = null
            scope.launch(ioDispatcher) { process.endMonitor(player) }
        }
    }

    private suspend fun watch(
        player: Int,
        canMonitor: () -> Boolean,
        meaning: suspend () -> ControllerMeaning?,
    ) {
        val own = meaning() ?: return
        val simulator = own.simulator()
        val roles = own.roles()
        if (!canMonitor() || !process.beginMonitor(player)) return
        monitoredPlayer = player
        var keptAlive = nowMs()
        // Start from the end: anything already in the log was pressed before this screen could act on it.
        var offset = process.readCaptures(0L).offset
        gate.live = true
        try {
            while (currentCoroutineContext().isActive) {
                if (nowMs() - keptAlive >= KEEP_ALIVE_MS && canMonitor()) {
                    process.beginMonitor(player)
                    keptAlive = nowMs()
                }
                val log = process.readCaptures(offset)
                offset = log.offset
                log.results.filterIsInstance<CaptureResult.Raw>().forEach { feed(it, simulator, roles) }
                delay(POLL_INTERVAL_MS)
            }
        } finally {
            gate.live = false
        }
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
                if (change.down) held += key else held -= key
                _presses.tryEmit(NavPress(key, change.down))
            }
    }

    private companion object {
        const val POLL_INTERVAL_MS = 30L

        // Short, so a monitor another screen closed under this one comes back quickly.
        const val KEEP_ALIVE_MS = 5_000L

        // Sticks are left out: their travel is not known here, and the D-pad covers every move.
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

/** Which player's screen to navigate, and how to read that controller's own meaning. */
class NavSession(
    val player: Int,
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
        navigator.start(current.player, canMonitor, current.meaning)
    }

    /** Read the controller's meaning again, after a profile or remap reset changed it. */
    fun refresh() {
        if (!navigable) return
        navigator.stop(endMonitor = false)
        navigable(true)
    }

    /** The screen is closing: stop, and drop the monitor this started. */
    fun close() {
        navigable = false
        navigator.stop(endMonitor = true)
    }
}
