package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.model.MirrorSeats
import com.odininputmirror.domain.usecase.AutoMirrorDecision

/**
 * Bounds how often the running daemon is asked for the same seats. It ignores a request that does not
 * match what it holds, so after [maxSends] the caller restarts it, which puts every controller in its
 * seat.
 */
internal class ArrangeWatch(
    private val maxSends: Int = 3,
) {
    private var asked: MirrorSeats? = null
    private var sends = 0

    /** Whether to ask for [seats] once more; false when asking has not helped. */
    fun mayAsk(seats: MirrorSeats): Boolean {
        if (seats != asked) {
            asked = seats
            sends = 0
        }
        return sends++ < maxSends
    }

    /** Any other decision means the seats are right, or that a new daemon will have them right. */
    fun onDecision(decision: AutoMirrorDecision) {
        if (decision !is AutoMirrorDecision.Arrange) asked = null
    }
}
