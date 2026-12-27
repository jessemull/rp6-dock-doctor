package com.odininputmirror.domain.supervisor

import com.odininputmirror.domain.model.ControllerDevice
import com.odininputmirror.domain.model.ExtraPadSlot
import org.junit.Assert.assertEquals
import org.junit.Test

class ExtraPadWatchTest {
    private val watch = ExtraPadWatch(warn = {})
    private val slot = ExtraPadSlot(slot = 2, source = "/dev/input/event11", sourceStableId = "uniq/b")
    private val internal = ControllerDevice("Built-in", "/dev/input/event3", "g", 1, isInternal = true)
    private val pad = ControllerDevice("Pad", slot.source, "p", 2, stableId = "uniq/b")
    private val dockPad = ControllerDevice("Dock Pad 2", "/dev/input/event20", "d", 3)

    @Test
    fun aPadWithItsDockPadIsRunning() {
        assertEquals(listOf(slot), watch.running(listOf(slot), listOf(internal, pad, dockPad)))
    }

    @Test
    fun aPadThatMovedNodesWasReleasedUntilItIsAskedForAgain() {
        val moved = pad.copy(path = "/dev/input/event12")
        assertEquals(emptyList<ExtraPadSlot>(), watch.running(listOf(slot), listOf(internal, moved, dockPad)))
        assertEquals(emptyList<ExtraPadSlot>(), watch.running(listOf(slot), listOf(internal, pad, dockPad)))

        watch.onRequested(listOf(slot))

        assertEquals(listOf(slot), watch.running(listOf(slot), listOf(internal, pad, dockPad)))
    }

    @Test
    fun aListWithoutTheBuiltInPadIsNotJudged() {
        assertEquals(listOf(slot), watch.running(listOf(slot), emptyList()))
    }
}
