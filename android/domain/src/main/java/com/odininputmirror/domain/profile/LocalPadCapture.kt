package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.repository.PressSource
import kotlin.math.abs

/**
 * The daemon's capture and monitor, run in the app on events it is handed: how the setup screen
 * hears a controller while undocked, when no daemon is running and Android delivers the pad itself.
 *
 * The rules are `capture.c`'s: a capture step latches on the first key press, or the first axis
 * pushed past [DEFLECTION] of its travel from rest, and swallows everything after it until the next
 * step. A press step reports every control going down and coming back up (an axis back under
 * [RELEASE]), and renewing one keeps what is held. Monitoring logs each event as read (`in`) and, through [forwarded], what the daemon would
 * write for it (`out`), so the test view lights the same tiles it would docked.
 *
 * The log is in memory and its offset counts results, not bytes; [player] is ignored, since only
 * the one pad being set up is ever fed.
 */
class LocalPadCapture(
    /** What the daemon would write for each event, with the user's remaps; null while unknown. */
    private val forwarded: () -> BindingSimulator? = { null },
) : PressSource {
    private val log = mutableListOf<CaptureResult>()
    private var want: CaptureKind? = null
    private var latched = false
    private var firstAxis: Int? = null
    private var firstSign = 0
    private var monitoring = false
    private val heldSigns = mutableMapOf<Int, Int>()
    private var simulator: BindingSimulator? = null

    // Bumped by every change of step, so a simulator built for an earlier one is not installed.
    private var epoch = 0

    /** Feed one event as read from the controller, with its axis's travel when it is an axis. */
    @Synchronized
    fun feed(
        event: PadEvent,
        range: AxisRange? = null,
    ) {
        if (want == CaptureKind.PRESS) {
            press(event, range)
            return
        }
        if (want != null) {
            capture(event, range)
            return
        }
        if (!monitoring || event.type == EV_SYN) return
        log += CaptureResult.Raw(event.type, event.code, event.value)
        simulator?.apply(event)?.filter { it.type != EV_SYN }?.forEach {
            log += CaptureResult.Forwarded(it.type, it.code, it.value)
        }
    }

    private fun capture(
        event: PadEvent,
        range: AxisRange?,
    ) {
        if (latched) return
        if (event.type == EV_KEY) {
            if (event.value == 1) latch(CaptureResult.Button(event.code))
            return
        }
        if (event.type != EV_ABS || range == null) return
        val span = range.maximum.toLong() - range.minimum
        if (span <= 0) return
        val moved = event.value.toLong() - range.rest
        if (abs(moved) < span * DEFLECTION) return
        val sign = if (moved < 0) -1 else 1
        if (want == CaptureKind.BUTTON) {
            latch(CaptureResult.AxisButton(event.code, sign))
            return
        }
        val first = firstAxis
        when {
            first == null -> {
                firstAxis = event.code
                firstSign = sign
            }
            first != event.code -> latch(CaptureResult.Stick(first, event.code, firstSign, sign))
        }
    }

    private fun press(
        event: PadEvent,
        range: AxisRange?,
    ) {
        if (event.type == EV_KEY) {
            if (event.value == 0 ||
                event.value == 1
            ) {
                log += CaptureResult.Press(axis = false, event.code, 0, event.value == 1)
            }
            return
        }
        if (event.type != EV_ABS || range == null) return
        val span = range.maximum.toLong() - range.minimum
        if (span <= 0) return
        val moved = event.value.toLong() - range.rest
        val sign = if (moved < 0) -1 else 1
        val held = heldSigns[event.code] ?: 0
        if (held != 0 && (sign != held || abs(moved) < span * RELEASE)) {
            log += CaptureResult.Press(axis = true, event.code, held, down = false)
            heldSigns.remove(event.code)
        }
        if ((heldSigns[event.code] ?: 0) == 0 && abs(moved) >= span * DEFLECTION) {
            log += CaptureResult.Press(axis = true, event.code, sign, down = true)
            heldSigns[event.code] = sign
        }
    }

    private fun latch(result: CaptureResult) {
        log += result
        latched = true
    }

    @Synchronized
    override fun beginCapture(
        kind: CaptureKind,
        player: Int,
    ): Boolean {
        epoch++
        monitoring = false
        if (kind != CaptureKind.PRESS || want != CaptureKind.PRESS) heldSigns.clear()
        want = kind
        latched = false
        firstAxis = null
        firstSign = 0
        return true
    }

    @Synchronized
    override fun endCapture(player: Int): Boolean {
        epoch++
        heldSigns.clear()
        want = null
        latched = false
        firstAxis = null
        return true
    }

    // [forwarded] blocks on privileged reads, so it runs outside the lock: [feed] takes that lock on
    // the main thread.
    override fun beginMonitor(player: Int): Boolean {
        val started =
            synchronized(this) {
                endCapture(player)
                if (monitoring) return true
                epoch
            }
        val built = forwarded()
        synchronized(this) {
            if (epoch == started) {
                simulator = built
                monitoring = true
            }
        }
        return true
    }

    @Synchronized
    override fun endMonitor(player: Int): Boolean {
        epoch++
        monitoring = false
        simulator = null
        return true
    }

    @Synchronized
    override fun readCaptures(offset: Long): CaptureRead {
        val start = if (offset > log.size) 0 else offset.toInt()
        return CaptureRead(results = log.subList(start, log.size).toList(), offset = log.size.toLong())
    }

    @Synchronized
    override fun clearCaptures() = log.clear()

    private companion object {
        const val EV_SYN = 0x00
        const val EV_KEY = 0x01
        const val EV_ABS = 0x03

        // capture.c's CAPTURE_DEFLECTION: past this share of an axis's full travel it counts as pressed.
        const val DEFLECTION = 0.35

        // capture.c's CAPTURE_RELEASE: a held axis counts as let go back under this share.
        const val RELEASE = 0.25
    }
}
