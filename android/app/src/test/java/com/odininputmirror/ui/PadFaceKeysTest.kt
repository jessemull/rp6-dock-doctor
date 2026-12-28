package com.odininputmirror.ui

import android.view.InputDevice
import android.view.KeyEvent
import com.odininputmirror.domain.model.GamepadRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PadFaceKeysTest {
    private val swapped =
        PadFaceKeys.differences { code ->
            when (code) {
                0x130 -> GamepadRole.B
                0x131 -> GamepadRole.A
                0x133 -> GamepadRole.X
                else -> null
            }
        }

    private val keys = PadFaceKeys().apply { update(mapOf(PAD to swapped)) }

    private fun press(
        keyCode: Int,
        scanCode: Int,
        source: Int = InputDevice.SOURCE_GAMEPAD,
    ) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0, 0, 1, scanCode, 0, source)

    @Test
    fun `only the buttons the layout changes are listed`() {
        assertEquals(mapOf(0x130 to KeyEvent.KEYCODE_BACK, 0x131 to KeyEvent.KEYCODE_DPAD_CENTER), swapped)
    }

    @Test
    fun `a swapped select button selects`() {
        val translated = keys.translate(press(KeyEvent.KEYCODE_BUTTON_B, 0x131), PAD)

        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, translated?.keyCode)
        assertNull(translated?.let { keys.translate(it, PAD) })
    }

    @Test
    fun `another pad and an unchanged button are left alone`() {
        assertNull(keys.translate(press(KeyEvent.KEYCODE_BUTTON_B, 0x131), "other"))
        assertNull(keys.translate(press(KeyEvent.KEYCODE_BUTTON_X, 0x133), PAD))
    }

    private companion object {
        const val PAD = "pad"
    }
}
