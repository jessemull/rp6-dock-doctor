package com.odininputmirror

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KeyLogTest {
    private fun down(
        keyCode: Int,
        repeat: Int = 0,
    ) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, repeat)

    @Test
    fun `a press names the button and where it came from`() {
        // The unit test runtime may name a key by its number, so ask it for the name.
        val name = KeyEvent.keyCodeToString(KeyEvent.KEYCODE_BUTTON_A).removePrefix("KEYCODE_")

        assertEquals("$name (scan 0) from pad", KeyLog.line(down(KeyEvent.KEYCODE_BUTTON_A), "pad"))
    }

    @Test
    fun `directions, repeats and releases are left out`() {
        assertNull(KeyLog.line(down(KeyEvent.KEYCODE_DPAD_UP), "pad"))
        assertNull(KeyLog.line(down(KeyEvent.KEYCODE_BUTTON_A, repeat = 1), "pad"))
        assertNull(KeyLog.line(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A), "pad"))
    }
}
