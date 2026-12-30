package com.odininputmirror.data

import com.odininputmirror.data.fixtures.MemorySharedPreferences
import com.odininputmirror.domain.model.ControllerDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeenPadsTest {
    private val prefs = MemorySharedPreferences()
    private val seen = SeenPads(prefs)

    private fun pad(
        name: String,
        stableId: String?,
        internal: Boolean = false,
        guid: String = "g",
    ) = ControllerDevice(
        name = name,
        path = "/dev/input/event9",
        guid = guid,
        controllerNumber = 2,
        isInternal = internal,
        stableId = stableId,
    )

    @Test
    fun aConnectedBluetoothPadIsRemembered() {
        seen.noteConnected(listOf(pad("Xbox Wireless Controller", "uniq/aa:bb:cc:33:00:63")))
        assertEquals(mapOf("AA:BB:CC:33:00:63" to "Xbox Wireless Controller"), SeenPads(prefs).all())
    }

    @Test
    fun builtInUsbUnnamedAndOwnVirtualPadsAreNotRemembered() {
        seen.noteConnected(
            listOf(
                pad("Retroid Pocket Controller", "uniq/aa:bb:cc:33:00:60", internal = true),
                pad("USB Pad", "serial/abc123"),
                pad("", "uniq/aa:bb:cc:33:00:61"),
                pad("Dock Pad 2", "uniq/aa:bb:cc:33:00:62"),
            ),
        )
        assertTrue(seen.all().isEmpty())
    }

    @Test
    fun aRenamedPadReplacesItsOldName() {
        seen.noteConnected(listOf(pad("Old", "uniq/aa:bb:cc:33:00:63")))
        seen.noteConnected(listOf(pad("New", "uniq/aa:bb:cc:33:00:63")))
        assertEquals(mapOf("AA:BB:CC:33:00:63" to "New"), seen.all())
    }

    @Test
    fun aPadThatIsNoLongerPairedIsForgotten() {
        seen.noteConnected(
            listOf(pad("A", "uniq/aa:bb:cc:33:00:63"), pad("B", "uniq/aa:bb:cc:a1:b2:c3")),
        )
        seen.retainOnly(setOf("AA:BB:CC:A1:B2:C3"))
        assertEquals(mapOf("AA:BB:CC:A1:B2:C3" to "B"), seen.all())
    }

    @Test
    fun clearForgetsEverything() {
        seen.noteConnected(listOf(pad("A", "uniq/aa:bb:cc:33:00:63")))
        seen.clear()
        assertTrue(seen.all().isEmpty())
    }
}
