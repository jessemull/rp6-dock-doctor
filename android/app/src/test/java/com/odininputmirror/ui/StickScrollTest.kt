package com.odininputmirror.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class StickScrollTest {
    private fun scrolled(
        framesPerSecond: Int,
        tilt: Float = 1f,
    ): Float = (1..framesPerSecond).sumOf { stickScrollPx(tilt, 1_000_000_000L / framesPerSecond).toDouble() }.toFloat()

    @Test
    fun aSecondScrollsTheSameAtAnyRefreshRate() {
        // The 34 px every 16 ms it has always been.
        assertEquals(2_125f, scrolled(60), 1f)
        assertEquals(2_125f, scrolled(120), 1f)
        assertEquals(-1_062.5f, scrolled(60, tilt = -0.5f), 1f)
    }

    @Test
    fun aStallDoesNotJumpThePage() {
        assertEquals(stickScrollPx(1f, 50_000_000), stickScrollPx(1f, 3_000_000_000), 0f)
        assertEquals(0f, stickScrollPx(1f, -5), 0f)
    }
}
