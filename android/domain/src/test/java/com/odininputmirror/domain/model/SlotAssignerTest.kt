package com.odininputmirror.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class SlotAssignerTest {
    private fun local() =
        ControllerDevice(
            name = "Retroid",
            path = "/dev/input/event1",
            guid = "internal",
            controllerNumber = 1,
            isInternal = true,
        )

    private fun external(
        path: String,
        number: Int,
        stableId: String? = null,
    ) = ControllerDevice(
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
        val devices =
            listOf(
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
        assertEquals(
            listOf(
                listOf("/dev/input/event10-hide"),
                listOf("/dev/input/event11-hide"),
                listOf("/dev/input/event12-hide"),
            ),
            assignment.extraPads.map { it.hideNodes },
        )
    }

    @Test
    fun dropsAVirtualMouseFromExtras() {
        val local = local()
        val p1 = external("/dev/input/event9", 2, stableId = "uniq/p1")
        val mouse =
            ControllerDevice(
                name = "Retroid Pocket Virtual Mouse",
                path = "/dev/input/event8",
                guid = "2022:3001",
                controllerNumber = 6,
                stableId = "uniq/mouse",
            )
        val p2 = external("/dev/input/event10", 3, stableId = "uniq/p2")
        val assignment = SlotAssigner.assign(listOf(local, p1, mouse, p2), local, p1, padPriorityIds = emptyList())
        assertEquals(listOf("/dev/input/event10"), assignment.extraPads.map { it.source })
    }

    @Test
    fun priorityListOrdersExtrasAfterP1() {
        val local = local()
        val p1 = external("/dev/input/event9", 2)
        val third = external("/dev/input/event11", 4, stableId = "uniq/cc")
        val second = external("/dev/input/event10", 3, stableId = "uniq/bb")
        val devices = listOf(local, p1, second, third)
        val assignment =
            SlotAssigner.assign(
                devices,
                local,
                p1,
                padPriorityIds = listOf("uniq/cc", "uniq/bb"),
            )
        assertEquals(listOf("/dev/input/event11", "/dev/input/event10"), assignment.extraPads.map { it.source })
    }

    @Test
    fun excludesPlayerOnesOwnRawNodeByStableId() {
        val local = local()
        val p1 = external("/dev/input/event9", 2, stableId = "uniq/e4:17:d8:a1:b2:c3")
        val p1Raw = external("/dev/input/event12", 6, stableId = "uniq/e4:17:d8:a1:b2:c3")
        val p2 = external("/dev/input/event10", 3, stableId = "uniq/e4:17:d8:d4:e5:f6")
        val assignment =
            SlotAssigner.assign(
                listOf(local, p1, p1Raw, p2),
                local,
                p1,
                padPriorityIds = emptyList(),
            )
        assertEquals(listOf("/dev/input/event10"), assignment.extraPads.map { it.source })
    }

    @Test
    fun excludesOwnVirtualDockPads() {
        val local = local()
        val p1 = external("/dev/input/event9", 2, stableId = "uniq/p1")
        val realP2 = external("/dev/input/event10", 3, stableId = "uniq/p2")
        val virtual =
            ControllerDevice(
                name = "Dock Pad 2",
                path = "/dev/input/event13",
                guid = "00000000000000020000000000002323",
                controllerNumber = 7,
                stableId = "uniq/virtual-should-not-matter",
            )
        val assignment =
            SlotAssigner.assign(
                listOf(local, p1, realP2, virtual),
                local,
                p1,
                padPriorityIds = emptyList(),
            )
        assertEquals(listOf("/dev/input/event10"), assignment.extraPads.map { it.source })
    }

    @Test
    fun priorityReorderMovesPadsThatAlreadyHaveSlots() {
        val local = local()
        val p1 = external("/dev/input/event9", 2, stableId = "uniq/p1")
        val bb = external("/dev/input/event10", 3, stableId = "uniq/bb")
        val cc = external("/dev/input/event11", 4, stableId = "uniq/cc")
        val previous =
            listOf(
                ExtraPadSlot(slot = 2, source = bb.path, sourceStableId = "uniq/bb"),
                ExtraPadSlot(slot = 3, source = cc.path, sourceStableId = "uniq/cc"),
            )
        val assignment =
            SlotAssigner.assign(
                listOf(local, p1, bb, cc),
                local,
                p1,
                padPriorityIds = listOf("uniq/cc", "uniq/bb"),
                previousExtras = previous,
            )
        assertEquals(listOf("uniq/cc", "uniq/bb"), assignment.extraPads.map { it.sourceStableId })
        assertEquals(listOf(2, 3), assignment.extraPads.map { it.slot })
    }

    @Test
    fun slotsStickWhenThereIsNoPriorityList() {
        val local = local()
        val p1 = external("/dev/input/event9", 2, stableId = "uniq/p1")
        val bb = external("/dev/input/event10", 3, stableId = "uniq/bb")
        val cc = external("/dev/input/event11", 4, stableId = "uniq/cc")
        val previous =
            listOf(
                ExtraPadSlot(slot = 2, source = cc.path, sourceStableId = "uniq/cc"),
                ExtraPadSlot(slot = 3, source = bb.path, sourceStableId = "uniq/bb"),
            )
        val assignment =
            SlotAssigner.assign(
                listOf(local, p1, bb, cc),
                local,
                p1,
                padPriorityIds = emptyList(),
                previousExtras = previous,
            )
        assertEquals(listOf("uniq/cc", "uniq/bb"), assignment.extraPads.map { it.sourceStableId })
        assertEquals(listOf(2, 3), assignment.extraPads.map { it.slot })
    }

    @Test
    fun configuredSlotsHardAllowlistIgnoresUnlistedPads() {
        val local = local()
        val p1 = external("/dev/input/event9", 2, stableId = "uniq/p1")
        val listed = external("/dev/input/event10", 3, stableId = "uniq/bb")
        val unlisted = external("/dev/input/event11", 4, stableId = "uniq/cc")
        val assignment =
            SlotAssigner.assign(
                listOf(local, p1, listed, unlisted),
                local,
                p1,
                controllerSlotIds = listOf("uniq/p1", "uniq/bb", "", ""),
            )
        assertEquals(listOf("uniq/bb"), assignment.extraPads.map { it.sourceStableId })
        assertEquals(listOf(2), assignment.extraPads.map { it.slot })
    }

    @Test
    fun configuredEmptyExtraSlotsLeaveDockPadsEmpty() {
        val local = local()
        val p1 = external("/dev/input/event9", 2, stableId = "uniq/p1")
        val other = external("/dev/input/event10", 3, stableId = "uniq/bb")
        val assignment =
            SlotAssigner.assign(
                listOf(local, p1, other),
                local,
                p1,
                controllerSlotIds = listOf("uniq/p1", "", "", ""),
            )
        assertEquals(emptyList<ExtraPadSlot>(), assignment.extraPads)
    }
}
