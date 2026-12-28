package com.odininputmirror.ui

import com.odininputmirror.domain.model.ControllerDevice
import org.junit.Assert.assertEquals
import org.junit.Test

class BuiltInControllerChoicesTest {
    @Test
    fun dockPadsAndTheForwardedPadAreNotOffered() {
        val retroid =
            ControllerDevice("Retroid Pocket Controller", "/dev/input/event7", "2022:3001", 1, isInternal = true)
        val playerOne = ControllerDevice("8BitDo N30 Pro 2", "/dev/input/event10", "2022:3001", 2)
        val dockPad = ControllerDevice("Dock Pad 2", "/dev/input/event13", "00000000000000030000000000002323", 3)

        val choices =
            builtInControllerChoices(listOf(retroid, playerOne, dockPad), forwardedPaths = listOf(playerOne.path))

        assertEquals(listOf(retroid), choices)
    }

    private val retroid =
        ControllerDevice("Retroid Pocket Controller", "/dev/input/event7", "2022:3001", 1)
    private val pad = ControllerDevice("8BitDo N30 Pro 2", "/dev/input/event10", "2dc8:2865", 2, isInternal = true)

    @Test
    fun withNothingForwardedEveryPhysicalPadIsOffered() {
        assertEquals(listOf(retroid, pad), builtInControllerChoices(listOf(retroid, pad), emptyList()))
    }

    @Test
    fun noForwardedPadIsOfferedWhicheverPlayerItPlaysAs() {
        val third = ControllerDevice("Xbox Controller", "/dev/input/event11", "045e:028e", 3)

        val choices = builtInControllerChoices(listOf(retroid, pad, third), listOf(pad.path, third.path))

        assertEquals(listOf(retroid), choices)
    }
}
