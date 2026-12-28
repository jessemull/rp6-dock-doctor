package com.odininputmirror.domain.profile

import com.odininputmirror.domain.model.CaptureResult

/** What a gesture on the controller amounts to in a Press to Map step. */
sealed interface PressVerdict {
    /** Everything was let go: map the control that went down first. */
    data class Commit(
        val result: CaptureResult,
    ) : PressVerdict

    /**
     * [held] was held past the hold time: a shortcut rather than an answer, so nothing is mapped. Kept
     * held, it comes again, [count] counting from 1, faster after the first few.
     */
    data class Hold(
        val held: CaptureResult.Press?,
        val count: Int = 1,
    ) : PressVerdict
}

/**
 * Turns a press step's downs and ups into what the user meant.
 *
 * A gesture starts with the first control down and ends when every control is up again. It maps the
 * control that went down first, and only then: a trigger's digital button at the end of its travel,
 * or a stick wobbling under a click, is part of the same gesture and never answers the next step.
 * Held past [holdMs] it is a hold instead, repeated for as long as it stays held.
 */
class PressTracker(
    private val holdMs: Long = HOLD_MS,
) {
    private val held = mutableSetOf<Pair<Boolean, Int>>()
    private var first: CaptureResult.Press? = null
    private var firstAt = 0L
    private var holds = 0
    private var nextHoldAt = 0L

    fun feed(
        press: CaptureResult.Press,
        nowMs: Long,
    ): PressVerdict? {
        val control = press.axis to press.code
        if (press.down) {
            if (held.isEmpty()) {
                first = press
                firstAt = nowMs
                nextHoldAt = nowMs + holdMs
            }
            held += control
            return null
        }
        // An up with no down: held from before the step opened.
        if (!held.remove(control) || held.isNotEmpty()) return null
        val chosen = first
        val wasHold = holds > 0
        reset()
        if (chosen == null || wasHold) return null
        return PressVerdict.Commit(
            if (chosen.axis) CaptureResult.AxisButton(chosen.code, chosen.sign) else CaptureResult.Button(chosen.code),
        )
    }

    /** [PressVerdict.Hold] each time the gesture's first control has been held to its next hold. */
    fun tick(nowMs: Long): PressVerdict? {
        if (!firstHeld() || nowMs < nextHoldAt) return null
        holds++
        nextHoldAt = nowMs + if (holds < FAST_AFTER) REPEAT_MS else FAST_REPEAT_MS
        return PressVerdict.Hold(first, holds)
    }

    /** Held long enough to show, so an ordinary press never flashes anything. */
    fun holding(nowMs: Long): Boolean = firstHeld() && nowMs - firstAt >= HOLD_SHOWN_AFTER_MS

    /** How long until the next [PressVerdict.Hold]. */
    fun untilNextHold(nowMs: Long): Long = (nextHoldAt - nowMs).coerceAtLeast(0)

    /** How many holds this gesture has given so far. */
    val holdCount: Int get() = holds

    /** The control the gesture started with, while it is still down. */
    val holdingControl: CaptureResult?
        get() =
            first?.takeIf { firstHeld() }?.let {
                if (it.axis) CaptureResult.AxisButton(it.code, it.sign) else CaptureResult.Button(it.code)
            }

    private fun firstHeld(): Boolean = first?.let { (it.axis to it.code) in held } == true

    fun reset() {
        held.clear()
        first = null
        holds = 0
    }

    companion object {
        const val HOLD_MS = 750L
        const val HOLD_SHOWN_AFTER_MS = 300L

        /** Between the first holds, then between every later one. */
        const val REPEAT_MS = 400L
        const val FAST_REPEAT_MS = 200L
        const val FAST_AFTER = 3
    }
}
