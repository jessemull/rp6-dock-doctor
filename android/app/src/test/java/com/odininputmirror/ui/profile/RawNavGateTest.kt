package com.odininputmirror.ui.profile

import android.view.InputDevice
import com.odininputmirror.ui.dockPadMatch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.InputDeviceBuilder

@RunWith(RobolectricTestRunner::class)
class RawNavGateTest {
    private var now = 0L
    private val gate = RawNavGate { now }.apply { live = true }

    private fun device(
        name: String,
        vendor: Int,
        product: Int,
    ): InputDevice =
        InputDeviceBuilder
            .newBuilder()
            .setName(name)
            .setVendorId(vendor)
            .setProductId(product)
            .build()

    @Test
    fun onlyTheControllerBeingMappedIsDropped() {
        gate.mapped = dockPadMatch(2)
        assertTrue(gate.shouldDrop(device("Dock Pad 2", 0x2323, 3)))
        assertFalse(gate.shouldDrop(device("Dock Pad 3", 0x2323, 4)))
        assertFalse(gate.shouldDrop(device("Retroid Pocket Controller", 0x2022, 0x3001)))
    }

    @Test
    fun aBrokenStreamLetsTheControllerBeingMappedBackIn() {
        gate.mapped = dockPadMatch(2)
        val own = device("Dock Pad 2", 0x2323, 3)
        now = 1
        assertTrue(gate.shouldDrop(own))
        now += 2_000
        assertTrue(gate.shouldDrop(own))
        now += 600
        assertFalse(gate.shouldDrop(own))
        assertTrue(gate.isMapped(own))
        assertFalse(gate.isMapped(device("Dock Pad 3", 0x2323, 4)))
        gate.live = false
        assertFalse(gate.isMapped(own))
    }

    @Test
    fun everyPadIsDroppedWhileItIsNotKnownWhichOneIsMapped() {
        assertTrue(gate.shouldDrop(device("Dock Pad 3", 0x2323, 4)))
        gate.mapped = dockPadMatch(2)
        assertTrue("a press with no device", gate.shouldDrop(null))
    }
}
