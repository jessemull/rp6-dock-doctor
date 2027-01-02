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
            abs(stickY) >= deadZone -> {
                holder = source
                y = stickY
            }
            holder == source -> clear()
        }
    }

    fun clear() {
        holder = null
        y = 0f
    }
}
