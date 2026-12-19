package com.odininputmirror.ui

import com.odininputmirror.domain.model.ControllerDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControllerSlotRowsTest {
    @Test
    fun connectedPadBackfillsTheCachedSlotName() {
        val pad = ControllerDevice(
            name = "Live Pad",
            path = "/dev/input/event9",
            guid = "pad",
            controllerNumber = 2,
            stableId = "uniq/aa",
        )
        val labeled = controllerSlotRows(
            slots = listOf("uniq/aa", "", "", ""),
            names = listOf("Old Name", "", "", ""),
            devices = listOf(pad),
            favoriteExternalName = null,
        )
        assertEquals("Live Pad", labeled.rows[0].displayName)
        assertTrue(labeled.rows[0].connected)
        assertEquals(listOf("Live Pad", "", "", ""), labeled.namesToBackfill)
    }

    @Test
    fun assignedMissingPadKeepsCachedNameAndShowsAway() {
        val labeled = controllerSlotRows(
            slots = listOf("uniq/aa", "", "", ""),
            names = listOf("Couch Pad", "", "", ""),
            devices = emptyList(),
            favoriteExternalName = "Favorite",
        )
        assertEquals("Couch Pad", labeled.rows[0].displayName)
        assertEquals(false, labeled.rows[0].connected)
        assertNull(labeled.namesToBackfill)
    }

    private fun pad(id: String, number: Int, name: String = "8BitDo N30 Pro 2", path: String = "/dev/input/event$number") =
        ControllerDevice(name = name, path = path, guid = "g", controllerNumber = number, stableId = id)

    @Test
    fun sameNamePadsGetTheEndOfTheirAddressAndKeepPlainSavedNames() {
        val first = pad("uniq/e4:17:d8:8f:f6:82", 2)
        val second = pad("uniq/e4:17:d8:c5:09:7d", 3)
        val labeled = controllerSlotRows(
            slots = listOf(first.stableId!!, second.stableId!!, "", ""),
            names = listOf("", "", "", ""),
            devices = listOf(first, second),
            favoriteExternalName = null,
        )

        assertEquals("8BitDo N30 Pro 2 (F6:82)", labeled.rows[0].displayName)
        assertEquals("8BitDo N30 Pro 2 (09:7D)", labeled.rows[1].displayName)
        assertEquals("8BitDo N30 Pro 2 (09:7D)", labeled.padLabels[second.stableId])
        assertEquals(listOf("8BitDo N30 Pro 2", "8BitDo N30 Pro 2", "", ""), labeled.namesToBackfill)
    }

    @Test
    fun sameNamePadsWithoutAnAddressAreNumberedAndAnAwayPadKeepsItsTag() {
        val live = pad("2dc8:2865/name/8bitdo n30 pro 2", 2)
        val labeled = controllerSlotRows(
            slots = listOf(live.stableId!!, "2dc8:2865/name/8bitdo n30 pro 2/2", "", ""),
            names = listOf("8BitDo N30 Pro 2", "8BitDo N30 Pro 2", "", ""),
            devices = listOf(live),
            favoriteExternalName = null,
        )

        assertEquals("8BitDo N30 Pro 2 (#1)", labeled.rows[0].displayName)
        assertEquals("8BitDo N30 Pro 2 (#2)", labeled.rows[1].displayName)
        assertEquals(false, labeled.rows[1].connected)
    }

    @Test
    fun aUniqueNameGetsNoTag() {
        val only = pad("uniq/e4:17:d8:8f:f6:82", 2)
        val labeled = controllerSlotRows(listOf(only.stableId!!, "", "", ""), listOf("", "", "", ""), listOf(only), null)
        assertEquals("8BitDo N30 Pro 2", labeled.rows[0].displayName)
        assertTrue(labeled.padLabels.isEmpty())
    }

    private val internal = ControllerDevice(
        name = "Retroid Pocket Controller",
        path = "/dev/input/event7",
        guid = "rp",
        controllerNumber = 1,
        isInternal = true,
    )
    private val slotOne = pad("uniq/e4:17:d8:8f:f6:82", 2, path = "/dev/input/event9")
    private val unassigned = pad("uniq/e4:17:d8:c5:09:7d", 3)
    private val slots = listOf(slotOne.stableId!!, "uniq/aa:bb:cc:dd:ee:02", "", "")
    private val devices = listOf(internal, slotOne, unassigned)

    @Test
    fun aPadThatIsNotForwardedPressesAsItself() {
        val id = identifyPressedPad(PressedPad("8BitDo N30 Pro 2", 3), devices, slots, forwardedSource = null)
        assertEquals(unassigned.stableId, id)
    }

    @Test
    fun aBuiltInPressNamesTheForwardedPadOnlyWhileForwarding() {
        val pressed = PressedPad("Retroid Pocket Controller", 1)
        assertEquals(slotOne.stableId, identifyPressedPad(pressed, devices, slots, forwardedSource = "/dev/input/event9"))
        assertNull(identifyPressedPad(pressed, devices, slots, forwardedSource = null))
    }

    @Test
    fun aDockPadPressNamesItsSlot() {
        assertEquals("uniq/aa:bb:cc:dd:ee:02", identifyPressedPad(PressedPad("Dock Pad 2", 8), devices, slots, null))
        assertNull(identifyPressedPad(PressedPad("Dock Pad 3", 9), devices, slots, null))
    }

    @Test
    fun anUnknownDeviceNamesNothing() {
        assertNull(identifyPressedPad(PressedPad("Keyboard", 0), devices, slots, null))
        assertNull(identifyPressedPad(PressedPad("Other", 7), devices, slots, null))
    }
}
