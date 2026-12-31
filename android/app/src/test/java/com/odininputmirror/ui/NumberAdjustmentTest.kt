package com.odininputmirror.ui

import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.ACTION_UP
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.input.key.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NumberAdjustmentTest {
    private var now = 1_000L
    private var number = 0L
    private val adjustment = NumberAdjustment { now }.apply { start() }

    private fun tap(
        keyCode: Int,
        afterMs: Long,
    ) {
        now += afterMs
        listOf(ACTION_DOWN, ACTION_UP).forEach { action ->
            adjustment.onKey(KeyEvent(android.view.KeyEvent(action, keyCode)), number, max = 5_000) {
                number = (it as Adjusted.To).number
            }
        }
    }

    @Test
    fun aHeldDirectionTakesLargerSteps() {
        tap(KEYCODE_DPAD_RIGHT, afterMs = 350)
        repeat(4) { tap(KEYCODE_DPAD_RIGHT, afterMs = 140) }
        assertEquals(250, number)
        tap(KEYCODE_DPAD_RIGHT, afterMs = 140)
        assertEquals(500, number)
    }

    @Test
    fun turningBackOrPausingReturnsToSmallSteps() {
        repeat(6) { tap(KEYCODE_DPAD_RIGHT, afterMs = 140) }
        assertEquals(500, number)
        tap(KEYCODE_DPAD_LEFT, afterMs = 140)
        assertEquals(450, number)
        repeat(5) { tap(KEYCODE_DPAD_LEFT, afterMs = 400) }
        assertEquals(200, number)
    }
}
