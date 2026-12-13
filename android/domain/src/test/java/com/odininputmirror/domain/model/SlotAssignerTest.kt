package com.odininputmirror.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class SlotAssignerTest {
    private fun local() = ControllerDevice(
        name = "Retroid",
        path = "/dev/input/event1",
        guid = "internal",
        controllerNumber = 1,
        isInternal = true,
    )

    private fun external(path: String, number: Int, stableId: String? = null) = ControllerDevice(
        name = "pad-$number",
        path = path,
        guid = "ext:$number",
        controllerNumber = number,
        stableId = stableId,
        hideNodePath = "$path-hide",
    )

    @Test
    fun assignsP2ThroughP4InControllerNumberOrder() {
        val local = local()
        val p1 = external("/dev/input/event9", 2, stableId = "uniq/p1")
        val devices = listOf(
            local,
            p1,
            external("/dev/input/event10", 3, stableId = "uniq/p2"),
            external("/dev/input/event11", 4, stableId = "uniq/p3"),
            external("/dev/input/event12", 5, stableId = "uniq/p4"),
        )
        val assignment = SlotAssigner.assign(devices, local, p1, padPriorityIds = emptyList())
        assertEquals(listOf(2, 3, 4), assignment.extraPads.map { it.slot })
        assertEquals(
            listOf("/dev/input/event10", "/dev/input/event11", "/dev/input/event12"),
            assignment.extraPads.map { it.source },
        )
    }

    @Test
    fun priorityListOrdersExtrasAfterP1() {
        val local = local()
        val p1 = external("/dev/input/event9", 2)
        val third = external("/dev/input/event11", 4, stableId = "uniq/cc")
        val second = external("/dev/input/event10", 3, stableId = "uniq/bb")
        val devices = listOf(local, p1, second, third)
        val assignment = SlotAssigner.assign(
            devices,
            local,
            p1,
            padPriorityIds = listOf("uniq/cc", "uniq/bb"),
        )
        assertEquals(listOf("/dev/input/event11", "/dev/input/event10"), assignment.extraPads.map { it.source })
    }
}