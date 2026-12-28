package com.odininputmirror.ui.profile

import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent
import com.odininputmirror.domain.model.CaptureKind
import com.odininputmirror.domain.model.CaptureRead
import com.odininputmirror.domain.model.CaptureResult
import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.FrameworkDevice
import com.odininputmirror.domain.model.MappingKey
import com.odininputmirror.domain.profile.AxisRange
import com.odininputmirror.domain.profile.LocalPadCapture
import com.odininputmirror.domain.repository.InputDeviceRepository
import com.odininputmirror.domain.repository.PressSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowInputDevice

@RunWith(RobolectricTestRunner::class)
class UndockedInputTest {
    private val pad = ShadowInputDevice.makeInputDeviceNamed("Pad")
    private val other = ShadowInputDevice.makeInputDeviceNamed("Other")
    private val capture = LocalPadCapture().apply { beginCapture(CaptureKind.PRESS, 1) }
    private val input = AndroidPadInput(capture, PadMatch("Pad", 0, 0))

    private fun key(
        action: Int,
        deviceId: Int = 1,
        scanCode: Int = 0x130,
        repeat: Int = 0,
    ) = KeyEvent(0L, 0L, action, KeyEvent.KEYCODE_BUTTON_A, repeat, 0, deviceId, scanCode)

    private fun offer(
        event: KeyEvent,
        device: InputDevice = pad,
    ) = input.offerKey(event, device)

    private val pressed get() = capture.readCaptures(0L).results.filterIsInstance<CaptureResult.Press>()

    @Test
    fun thePadBeingSetUpIsConsumedAndFedByScanCode() {
        assertTrue(offer(key(KeyEvent.ACTION_DOWN)))
        // A repeat and a key with no scan code (a hat's synthesized D-pad key) add nothing.
        assertTrue(offer(key(KeyEvent.ACTION_DOWN, repeat = 1)))
        assertTrue(offer(key(KeyEvent.ACTION_DOWN, scanCode = 0)))
        assertTrue(offer(key(KeyEvent.ACTION_UP)))
        assertEquals(listOf(true, false), pressed.map { it.down })
        assertFalse(offer(key(KeyEvent.ACTION_DOWN), other))
    }

    @Test
    fun releasesOfKeysHeldIntoNavigatingAreConsumedForEachDevice() {
        offer(key(KeyEvent.ACTION_DOWN, deviceId = 1))
        offer(key(KeyEvent.ACTION_DOWN, deviceId = 2))
        input.navigating = true
        assertTrue(offer(key(KeyEvent.ACTION_UP, deviceId = 1)))
        assertTrue(offer(key(KeyEvent.ACTION_UP, deviceId = 2)))
        assertFalse(offer(key(KeyEvent.ACTION_DOWN)))
    }

    @Test
    fun undockedSetupRefusesAPadAndroidReadsItsOwnWay() {
        register(pad)
        var listed: FrameworkDevice? = null
        val setup = UndockedSetup(SetupPressSource(RecordingPresses()), listing { listed }) { _, _, _ -> null }

        assertFalse(setup.open(MappingKey("045e:02e0"), "/dev/input/event9", 1))
        listed = FrameworkDevice("/dev/input/event9", "Pad", 0, 0, keyLayoutFile = "/system/usr/keylayout/Vendor.kl")
        assertFalse(setup.open(MappingKey("045e:02e0"), "/dev/input/event9", 1))
        assertNull(AndroidPadInput.active)
    }

    @Test
    fun undockedSetupReadsAPadWithTheStockLayout() {
        register(pad)
        val listed =
            FrameworkDevice("/dev/input/event9", "Pad", 0, 0, keyLayoutFile = "/system/usr/keylayout/Generic.kl")
        val setup = UndockedSetup(SetupPressSource(RecordingPresses()), listing { listed }) { _, _, _ -> null }

        assertTrue(setup.open(MappingKey("045e:02e0"), "/dev/input/event9", 1))
        assertNotNull(AndroidPadInput.active)
        setup.close()
    }

    @Test
    fun aHatLetGoWhileNavigatingPressesAgainAfterwards() {
        val travel = AxisRange(-1, 1, 0)
        input.follow(0x10, 1, travel)
        input.navigating = true
        capture.endCapture(1)
        input.follow(0x10, 0, travel)
        input.navigating = false
        capture.beginCapture(CaptureKind.PRESS, 1)
        input.follow(0x10, 1, travel)

        assertEquals(2, pressed.count { it.down })
    }

    private fun register(device: InputDevice) =
        shadowOf(RuntimeEnvironment.getApplication().getSystemService(InputManager::class.java))
            .addInputDevice(device)

    private fun listing(listed: () -> FrameworkDevice?) =
        object : InputDeviceRepository {
            override fun getConnectedControllers() = emptyList<ControllerDevice>()

            override fun frameworkDevice(path: String) = listed()
        }

    @Test
    fun theRealPadBehindATwinIsSwallowedAndNeverRead() {
        val twinned = AndroidPadInput(capture, PadMatch("Pad", 0, 0), listOf(PadMatch("Other", 0, 0)))

        assertTrue(twinned.offerKey(key(KeyEvent.ACTION_DOWN), other))

        assertTrue(pressed.isEmpty())
    }

    @Test
    fun androidAxisValuesAreScaledBackToTheTravelTheyCameFrom() {
        assertEquals(AxisRange(-1, 1, 0), AndroidPadInput.travelOf(0x10, -1f))
        assertEquals(AxisRange(-32_767, 32_767, 0), AndroidPadInput.travelOf(0x00, -1f))
        assertEquals(AxisRange(0, 32_767, 0), AndroidPadInput.travelOf(0x09, 0f))
        assertEquals(-1, AndroidPadInput.rawValue(-1f, 0x10))
        assertEquals(-32_767, AndroidPadInput.rawValue(-1f, 0x00))
        assertEquals(16_384, AndroidPadInput.rawValue(0.5f, 0x09))
    }

    @Test
    fun closingUndockedSetupHandsPressesBackToTheDaemon() {
        val daemon = RecordingPresses()
        val local = RecordingPresses()
        val presses = SetupPressSource(daemon)
        val devices =
            object : InputDeviceRepository {
                override fun getConnectedControllers() = emptyList<ControllerDevice>()
            }
        val setup = UndockedSetup(presses, devices) { _, _, _ -> null }
        presses.use(local)
        AndroidPadInput.active = input

        setup.close()
        presses.clearCaptures()

        assertNull(AndroidPadInput.active)
        assertEquals(1, daemon.clears)
        assertEquals(0, local.clears)
    }

    @Test
    fun setupPressSourceReadsWhicheverSourceIsInUse() {
        val daemon = RecordingPresses()
        val local = RecordingPresses()
        val presses = SetupPressSource(daemon)
        presses.use(local)
        presses.clearCaptures()
        presses.useDaemon()
        presses.clearCaptures()
        assertEquals(1, local.clears)
        assertEquals(1, daemon.clears)
    }

    private class RecordingPresses : PressSource {
        var clears = 0

        override fun beginCapture(
            kind: CaptureKind,
            player: Int,
        ) = true

        override fun endCapture(player: Int) = true

        override fun beginMonitor(player: Int) = true

        override fun endMonitor(player: Int) = true

        override fun readCaptures(offset: Long) = CaptureRead(emptyList(), offset)

        override fun clearCaptures() {
            clears++
        }
    }
}
