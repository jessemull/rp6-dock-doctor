package com.odininputmirror.data

import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.InputDeviceBuilder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiagnosticsReportDevicesTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun everyInputDeviceIsListedWithWhatDecidesItsFate() {
        val device =
            InputDeviceBuilder
                .newBuilder()
                .setId(7)
                .setName("Spare Pad")
                .setVendorId(0x2dc8)
                .setProductId(0x301b)
                .setSources(InputDevice.SOURCE_GAMEPAD)
                .build()
        val inputs = shadowOf(context.getSystemService(InputManager::class.java))
        inputs.addInputDevice(device)
        inputs.addInputDeviceKeys(7, intArrayOf(KeyEvent.KEYCODE_BUTTON_A))

        val report = InputMirrorGraph(context, forceDockMode = false).buildDiagnosticsReport("app")

        assertTrue(report, report.contains("#7 \"Spare Pad\" vendor=0x2dc8 product=0x301b sources=0x00000401"))
    }
}
