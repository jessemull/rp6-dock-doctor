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
}
