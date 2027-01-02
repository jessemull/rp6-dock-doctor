package com.odininputmirror.ui

import android.view.InputDevice
import com.odininputmirror.ui.profile.RawNavGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.InputDeviceBuilder

@RunWith(RobolectricTestRunner::class)
class GatedMotionTest {
    private var now = 1L
    private val gate = RawNavGate { now }.apply { mapped = dockPadMatch(2) }
    private val directions = HeldDirections()
    private val scroll = HeldScroll(deadZone = 0.25f)
    private val motion = GatedMotion(gate, directions, scroll)
    private val mapped = dockPad(2)

    private fun dockPad(player: Int): InputDevice =
        InputDeviceBuilder
            .newBuilder()
            .setName("Dock Pad $player")
            .setVendorId(0x2323)
            .setProductId(player + 1)
            .build()

    @Test
    fun whatWasHeldAsTheStreamTookOverEndsWhenItIsLetGo() {
        assertFalse(motion.drops(MAPPED, mapped, DOWN, 1f))
        directions.moved(MAPPED, DOWN)
        scroll.moved(MAPPED, 1f)
        gate.live = true

        assertTrue("still held", motion.drops(MAPPED, mapped, DOWN, 1f))
        assertEquals(DOWN, directions.held)
        assertEquals(1f, scroll.y)

        assertTrue(motion.drops(MAPPED, mapped, 0, 0f))
        assertEquals(0, directions.held)
        assertEquals(0f, scroll.y)
    }

    @Test
    fun aDirectionHeldOnTheStreamEndsOnceItIsFoundBroken() {
        gate.live = true
        directions.moved(HeldDirections.RAW, DOWN)
        assertTrue(motion.drops(MAPPED, mapped, 0, 0f))
        assertEquals("the stream may still answer", DOWN, directions.held)
        assertFalse("another controller", motion.drops(OTHER, dockPad(3), 0, 0f))
        assertEquals(DOWN, directions.held)

        now += 2_000
        motion.drops(MAPPED, mapped, 0, 0f)
        now += 600
        assertFalse(motion.drops(MAPPED, mapped, 0, 0f))
        assertEquals(0, directions.held)
    }

    private companion object {
        const val MAPPED = 7
        const val OTHER = 8
        const val DOWN = 20
    }
}
