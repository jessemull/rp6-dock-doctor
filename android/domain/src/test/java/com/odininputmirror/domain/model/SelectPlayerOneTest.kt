package com.odininputmirror.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelectPlayerOneTest {
    private val local =
        ControllerDevice(
            name = "Built-in",
            path = "/dev/input/event1",
            guid = "internal",
            controllerNumber = 1,
            isInternal = true,
        )
    private val padA =
        ControllerDevice(
            name = "Pad A",
            path = "/dev/input/event9",
            guid = "2dc8:301b",
            controllerNumber = 2,
            stableId = "uniq/aa",
        )
    private val padB =
        ControllerDevice(
            name = "Pad B",
            path = "/dev/input/event10",
            guid = "2dc8:301b",
            controllerNumber = 3,
            stableId = "uniq/bb",
        )

    @Test
    fun assignedPlayerOneIgnoresOtherPads() {
        val picked =
            listOf(local, padA, padB).selectPlayerOne(
                local,
                controllerSlotIds = listOf("uniq/bb", "", "", ""),
            )
        assertEquals(padB, picked)
    }

    @Test
    fun emptyPlayerOneAutoPicksAPadNotReservedForExtras() {
        val picked =
            listOf(local, padA, padB).selectPlayerOne(
                local,
                controllerSlotIds = listOf("", "uniq/bb", "", ""),
            )
        assertEquals(padA, picked)
    }

    @Test
    fun emptyPlayerOneDoesNotStealThePadAssignedToControllerTwo() {
        val picked =
            listOf(local, padB).selectPlayerOne(
                local,
                controllerSlotIds = listOf("", "uniq/bb", "", ""),
            )
        assertNull(picked)
    }

    @Test
    fun emptySlotsKeepManualPickRules() {
        val picked =
            listOf(local, padA, padB).selectPlayerOne(
                local,
                controllerSlotIds = ControllerSlots.empty(),
                manualGuid = padB.guid,
                manualName = padB.name,
                manualId = padB.stableId,
            )
        assertEquals(padB, picked)
    }
}
