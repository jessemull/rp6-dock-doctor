package com.odininputmirror.domain.mode

import com.odininputmirror.domain.model.DockController
import com.odininputmirror.domain.model.PadMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ModeControllerTest {
    @Test
    fun undockedIsAlwaysHandheld() {
        for (controller in DockController.values()) {
            assertEquals(PadMode.Handheld, ModeController.desiredMode(false, true, controller))
        }
    }

    @Test
    fun dockedWithTheRetroidsButtonsIsHandheld() {
        assertEquals(PadMode.Handheld, ModeController.desiredMode(true, true, DockController.BuiltIn))
    }

    @Test
    fun dockedWithMyControllerIsTvPadOrPending() {
        assertEquals(PadMode.TvPad, ModeController.desiredMode(true, true, DockController.External))
        assertEquals(PadMode.Pending, ModeController.desiredMode(true, false, DockController.External))
    }
}
