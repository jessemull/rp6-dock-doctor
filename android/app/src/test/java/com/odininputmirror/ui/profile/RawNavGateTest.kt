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
    private val gate = RawNavGate { 0L }.apply { live = true }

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
    fun everyPadIsDroppedWhileItIsNotKnownWhichOneIsMapped() {
        assertTrue(gate.shouldDrop(device("Dock Pad 3", 0x2323, 4)))
        gate.mapped = dockPadMatch(2)
        assertTrue("a press with no device", gate.shouldDrop(null))
    }
}
