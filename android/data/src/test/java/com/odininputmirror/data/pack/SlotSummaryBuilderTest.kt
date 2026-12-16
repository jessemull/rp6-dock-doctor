package com.odininputmirror.data.pack

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ExtraPadSlot
import com.odininputmirror.domain.model.MirrorSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class SlotSummaryBuilderTest {
    @Test
    fun extraSlotPrefersStableIdOverARecycledPath() {
        val local = device("Built-in", "/dev/input/event1", number = 1, internal = true, stableId = "uniq/local")
        val playerOne = device("P1", "/dev/input/event9", number = 2, stableId = "uniq/p1")
        val recycledWrong = device("Wrong", "/dev/input/event10", number = 3, stableId = "uniq/other")
        val extra = device("P2", "/dev/input/event11", number = 4, stableId = "uniq/p2")
        val settings = MirrorSettings(
            controllerSlotIds = listOf("uniq/p1", "uniq/p2", "", ""),
            startedExtraPads = listOf(
                ExtraPadSlot(slot = 2, source = "/dev/input/event10", sourceStableId = "1234:5678/uniq/p2"),
            ),
        )

        val lines = buildSlotSummary(listOf(local, playerOne, recycledWrong, extra), settings)

        assertEquals("P1: P1", lines[0])
        assertEquals("P2: P2", lines[1])
    }

    @Test
    fun assignedAwayPlayerOneKeepsWaitingCopy() {
        val local = device("Built-in", "/dev/input/event1", number = 1, internal = true, stableId = "uniq/local")
        val settings = MirrorSettings(
            controllerSlotIds = listOf("uniq/p1", "uniq/p2", "", ""),
            favoriteExternalName = "Couch Pad",
        )

        val lines = buildSlotSummary(listOf(local), settings)

        assertEquals("P1: waiting for Couch Pad", lines[0])
        assertEquals("P2: (Away)", lines[1])
    }

    private fun device(
        name: String,
        path: String,
        number: Int,
        internal: Boolean = false,
        stableId: String,
    ) = ControllerDevice(
        name = name,
        path = path,
        guid = name,
        controllerNumber = number,
        isInternal = internal,
        stableId = stableId,
    )
}
