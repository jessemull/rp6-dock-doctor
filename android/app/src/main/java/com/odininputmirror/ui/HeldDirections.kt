package com.odininputmirror.ui

/**
 * The direction held on any controller, as a D-pad key code, or 0. The newest push wins, and only the
 * controller that made it ends it: another one's idle stick reports its centre all the time.
 */
internal class HeldDirections {
    private val last = mutableMapOf<Int, Int>()
    private var holder: Int? = null

    var held = 0
        private set

    /** [source], a device id or [RAW], now points in [direction]. Whether that changed what is held. */
    fun moved(
        source: Int,
        direction: Int,
    ): Boolean {
        if (last.put(source, direction) == direction) return false
        if (direction == 0 && holder != source) return false
        holder = source
        held = direction
        return true
    }

    /** [source] let go of [direction], which is nothing when it has since moved on to another. */
    fun released(
        source: Int,
        direction: Int,
    ): Boolean = last[source] == direction && moved(source, 0)

    fun clear() {
        last.clear()
        holder = null
        held = 0
    }

    companion object {
        /** The raw stream of the controller being mapped, which is no Android device. */
        const val RAW = Int.MIN_VALUE
    }
}
