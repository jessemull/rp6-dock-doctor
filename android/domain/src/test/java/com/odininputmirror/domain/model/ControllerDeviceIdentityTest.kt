package com.odininputmirror.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ControllerDeviceIdentityTest {
    @Test
    fun selectExternalControllerSkipsThisAppsDockPads() {
        val local =
            ControllerDevice(
                name = "Retroid",
                path = "/dev/input/event1",
                guid = "internal",
                controllerNumber = 1,
                isInternal = true,
            )
        val dockPad =
            ControllerDevice(
                name = "Dock Pad 2",
                path = "/dev/input/event13",
                guid = "00000000000000020000000000002323",
                controllerNumber = 7,
                stableId = "uniq/virtual",
            )
        val real =
            ControllerDevice(
                name = "8BitDo",
                path = "/dev/input/event9",
                guid = "2dc8:301b",
                controllerNumber = 2,
                stableId = "uniq/real",
            )

        assertEquals(real, listOf(local, dockPad, real).selectExternalController(local, manualGuid = null))
        assertNull(listOf(local, dockPad).selectExternalController(local, manualGuid = null))
    }

    @Test
    fun aGuidSuffixOfTheVirtualVendorIsOwnDockPad() {
        val byGuid =
            ControllerDevice(
                name = "Something else",
                path = "/dev/input/event4",
                guid = "00000000000000010000000000002323",
                controllerNumber = 3,
            )
        assertEquals(true, byGuid.isOwnVirtualDockPad())
    }

    @Test
    fun aDockPadNameIsOwnEvenWithoutTheVirtualGuid() {
        val byName =
            ControllerDevice(
                name = "Dock Pad 3",
                path = "/dev/input/event14",
                guid = "2dc8:301b",
                controllerNumber = 8,
            )
        assertEquals(true, byName.isOwnVirtualDockPad())
    }
}
