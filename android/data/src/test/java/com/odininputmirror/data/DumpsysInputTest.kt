package com.odininputmirror.data

import com.odininputmirror.domain.model.FrameworkDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DumpsysInputTest {
    private fun fixture() = checkNotNull(javaClass.getResource("/dumpsys-input-rp6.txt")).readText()

    @Test
    fun theRetroidsOwnControllerReadsThroughTheGenericLayout() {
        val devices = parseDumpsysInput(fixture())
        val pad = devices.single { it.path == "/dev/input/event7" }
        assertEquals(
            FrameworkDevice(
                "/dev/input/event7",
                "Retroid Pocket Controller",
                0x2022,
                0x3001,
                "/system/usr/keylayout/Generic.kl",
                "0000000000000000000000000000000000000000",
            ),
            pad,
        )
        assertTrue(pad.usesGenericLayout)
    }

    @Test
    fun onlyTheEventHubSectionIsRead() {
        val devices = parseDumpsysInput(fixture())
        // The nine Event Hub devices; the window list's numbered lines further down are not devices.
        assertEquals(9, devices.size)
        assertFalse(devices.any { it.name.startsWith("name=") })
    }

    @Test
    fun anEmptyOrOwnLayoutIsNotTheGenericOne() {
        val devices = parseDumpsysInput(fixture())
        val mouse = devices.single { it.path == "/dev/input/event8" }
        assertEquals(null, mouse.keyLayoutFile)
        assertFalse(mouse.usesGenericLayout)
        assertFalse(devices.single { it.path == "/dev/input/event0" }.usesGenericLayout)
    }

    @Test
    fun uniqueIdIsCopiedWhenTheNodeReportsOne() {
        val text =
            """
            Event Hub State:
              Devices:
                9: Xbox Wireless Controller
                  Path: /dev/input/event10
                  UniqueId: e4:17:d8:a1:b2:c3
                  Identifier: bus=0x0005, vendor=0x045e, product=0x02e0, version=0x0001
            Input Reader State:
                0: name='window'
            """.trimIndent()

        assertEquals("e4:17:d8:a1:b2:c3", parseDumpsysInput(text).single().uniqueId)
        assertEquals("<virtual>", parseDumpsysInput(fixture()).single { it.path == "<virtual>" }.uniqueId)
    }

    @Test
    fun aPadAddedUndockedIsListedWithItsIds() {
        val text =
            """
            Event Hub State:
              Devices:
                9: 8BitDo Ultimate 2C Wireless Controller
                  Path: /dev/input/event10
                  Identifier: bus=0x0003, vendor=0x2022, product=0x3001, version=0x0001
                  KeyLayoutFile: /vendor/usr/keylayout/Vendor_2dc8_310a.kl
            Input Reader State:
                0: name='window'
            """.trimIndent()
        val pad = parseDumpsysInput(text).single()
        assertEquals("8BitDo Ultimate 2C Wireless Controller", pad.name)
        assertFalse(pad.usesGenericLayout)
    }
}
