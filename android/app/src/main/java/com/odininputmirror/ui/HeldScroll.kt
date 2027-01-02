package com.odininputmirror.ui

import kotlin.math.abs

/** How far the right stick is pushed, on whichever controller pushed it last. Only that one's stick ends it. */
internal class HeldScroll(
    private val deadZone: Float,
) {
    private var holder: Int? = null

    /** 0 unless a stick is pushed past the dead zone. */
    var y = 0f
        private set

    fun moved(
        source: Int,
        stickY: Float,
    ) {
        when {
            !isRest(stickY) -> {
                holder = source
                y = stickY
            }
            holder == source -> clear()
        }
    }

    fun isRest(stickY: Float) = abs(stickY) < deadZone

    fun clear() {
        holder = null
        y = 0f
    }
}
