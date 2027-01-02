package com.odininputmirror.ui

import android.view.InputDevice
import com.odininputmirror.ui.profile.RawNavGate

/**
 * Keeps what is held right as a mapping screen moves between what Android delivers and the raw stream.
 * Whichever of the two saw a direction or stick pushed may not be the one that sees it let go.
 */
internal class GatedMotion(
    private val gate: RawNavGate,
    private val directions: HeldDirections,
    private val scroll: HeldScroll,
) {
    /** Whether to ignore a motion event from [device], whose D-pad or left stick points in [direction]. */
    fun drops(
        source: Int,
        device: InputDevice?,
        direction: Int,
        stickY: Float,
    ): Boolean {
        if (gate.shouldDrop(device)) {
            // Pushed before the stream took over, which then never saw it pushed.
            if (direction == 0) directions.moved(source, 0)
            if (scroll.isRest(stickY)) scroll.moved(source, stickY)
            return true
        }
        // The stream has broken, and will not say that a direction held on it was let go.
        if (gate.isMapped(device)) directions.moved(HeldDirections.RAW, 0)
        return false
    }
}
